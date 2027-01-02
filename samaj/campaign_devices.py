"""Admin-approved Android sign-in for registered households.

A request ID locates an enrollment. The displayed code is for comparison
only. A login requires a fresh proof from the approved phone. Mongo's
unique mobile _id holds the sole active device and session for that number.
"""
import base64
import binascii
import hmac
import re
import secrets
from datetime import datetime, timedelta, timezone

from bson import ObjectId
from flask import current_app as app, g, jsonify, request, session
from pymongo.errors import DuplicateKeyError

from .registration import normalize_public_mobile
from .tenancy import scope_for_session


def _now():
    return datetime.now(timezone.utc)


def _fresh(until):
    return bool(until and until.replace(tzinfo=timezone.utc) > _now())


def _db():
    return app.get_collection().database


def _payload():
    data = request.get_json(silent=True)
    return data if isinstance(data, dict) else {}


def _decode(value):
    if not isinstance(value, str) or len(value) != 44:
        return None
    try:
        data = base64.b64decode(value, validate=True)
    except (ValueError, binascii.Error):
        return None
    return data if len(data) == 32 else None


def _city(city_id):
    if not isinstance(city_id, (str, ObjectId)) or not city_id:
        return None
    cities = app.get_cities_collection()
    city = cities.find_one({"_id": city_id})
    if not city and ObjectId.is_valid(city_id):
        city = cities.find_one({"_id": ObjectId(city_id)})
    return city if city and city.get("isActive") else None


def _name(value):
    if isinstance(value, dict):
        return value.get("en") or value.get("mr") or ""
    return str(value or "")


def _member(mobile, city_id, record_id=None, *, for_profile=False):
    numbers = [prefix + mobile for prefix in ("", "+91", "91", "0091", "0")]
    query = {"cityId": city_id} if city_id is not None else {}
    if record_id is not None:
        query["_id"] = record_id
    else:
        query["$or"] = [{"mobileNumber": {"$in": numbers}},
                        {"familyMembers.contactNumber": {"$in": numbers}}]
    projection = None if for_profile else {
        "mobileNumber": 1, "firstName": 1, "middleName": 1, "lastName": 1,
        "familyMembers": 1, "isDeceased": 1, "cityId": 1,
    }
    for doc in app.get_collection().find(query, projection):
        if not doc.get("cityId") or (city_id is not None and doc.get("cityId") != city_id):
            continue
        if not doc.get("isDeceased") and normalize_public_mobile(doc.get("mobileNumber")) == mobile:
            name = " ".join(filter(None, (_name(doc.get(k)) for k in ("firstName", "middleName", "lastName"))))
            member = {"registrationId": doc["_id"], "memberType": "member", "name": name}
            if for_profile:
                member.update(document=doc, relationship="Head of family")
            return member
        for relative in doc.get("familyMembers") or []:
            if not isinstance(relative, dict) or relative.get("isDeceased"):
                continue
            if normalize_public_mobile(relative.get("contactNumber")) == mobile:
                member = {"registrationId": doc["_id"], "memberType": "family",
                          "name": _name(relative.get("name"))}
                if for_profile:
                    relation = relative.get("relationToApplicant") or relative.get("relation")
                    member.update(document=doc, relationship=_name(relation) or "Family member")
                return member
    return None


def _eligible(row, *, for_profile=False):
    city = _city(row["cityId"])
    if not city:
        return None
    member = _member(row["mobile"], row["registrationCityId"], row["registrationId"],
                     for_profile=for_profile)
    if member and member["memberType"] == row["memberType"]:
        if for_profile:
            # Reuse the exact registration checked above, including its BSON city ID.
            g.approved_family = {**member, "cityName": city.get("name", "")}
        return city


def _request_row(request_id):
    if not isinstance(request_id, str) or not re.fullmatch(r"[0-9a-f]{48}", request_id):
        return None
    return _db()["campaign_device_requests"].find_one({"_id": request_id})


def _active(row):
    return _db()["campaign_devices"].find_one({
        "_id": row["mobile"], "requestId": row["_id"], "status": "approved",
    })


def _public(row):
    return {
        "requestId": row["_id"], "mobileMasked": "******" + row["mobile"][-4:],
        "requestedAt": row["requestedAt"].replace(tzinfo=timezone.utc).isoformat(),
        **{k: row[k] for k in ("code", "name", "cityName", "deviceName", "status", "memberType")},
    }


def _admin_scope():
    from .app import current_role, current_tenant_scope, is_staff_session
    if not is_staff_session():
        return None
    if current_role() == "super_admin":
        return {}
    if current_role() == "admin":
        return {"cityId": current_tenant_scope().city_id}
    return None


_AUTO_SETTING = {"_id": "campaign_first_device_auto_approval"}


def _auto_enabled():
    setting = app.get_settings_collection().find_one(_AUTO_SETTING)
    if setting is None:
        return app.config["AUTO_APPROVE_FIRST_DEVICE"]
    return setting.get("enabled") is True


def _auto_setting():
    # Only the global super-admin scope is empty. City scopes include cityId.
    if _admin_scope() != {}:
        return jsonify(error="Super admin access required."), 403
    if request.method == "PUT":
        enabled = _payload().get("enabled")
        if not isinstance(enabled, bool):
            return jsonify(error="Choose On or Off."), 400
        app.get_settings_collection().update_one(
            _AUTO_SETTING,
            {"$set": {"enabled": enabled, "updatedAt": _now(), "updatedBy": session["user_id"]}},
            upsert=True,
        )
    response = jsonify(enabled=_auto_enabled())
    response.cache_control.no_store = True
    return response


def _request_phone():
    data = _payload()
    mobile = normalize_public_mobile(data.get("mobileNumber"))
    city = _city(data.get("cityId"))
    secret = _decode(data.get("secret"))
    if (not secret or not isinstance(data.get("mobileNumber"), str)
            or not re.fullmatch(r"[6-9][0-9]{9}", mobile)):
        return jsonify(error="Invalid device request."), 400
    registration_city = city["_id"] if city else None
    member = _member(mobile, registration_city) if city else None
    if not member and isinstance(registration_city, ObjectId):
        # Earlier imports stored a string reference to the same city.
        registration_city = str(registration_city)
        member = _member(mobile, registration_city)
    if not member:
        return jsonify(error="No active membership for this number and city."), 403

    requests = _db()["campaign_device_requests"]
    pending = [r for r in requests.find({"mobile": mobile, "status": "pending"})
               if _fresh(r.get("expiresAt"))]
    if len(pending) >= 5:
        return jsonify(error="Too many pending requests. Contact your city admin."), 429
    previous = _db()["campaign_devices"].find_one({"_id": mobile})
    if previous and previous["cityId"] != city["_id"] and previous["status"] == "approved":
        return jsonify(error="Contact the admin to revoke the previous city device first."), 403
    now = _now()
    row = {
        "_id": secrets.token_hex(24), "mobile": mobile, "secret": secret,
        "code": f"{secrets.randbelow(1000000):06d}",
        "deviceName": str(data.get("deviceName") or "Android").strip()[:80],
        "cityId": city["_id"], "registrationCityId": registration_city,
        "cityName": city["name"], **member,
        "status": "pending", "requestedAt": now, "expiresAt": now + timedelta(days=2),
        "previousId": previous["requestId"] if previous else None,
    }
    # Only fresh first enrollments may use this path. Turning on the setting
    # never promotes existing requests, replacements or revoked devices.
    auto = (data.get("supportsFirstEnrollment") is True and _auto_enabled()
            and previous is None
            and not pending and not requests.find_one({"mobile": mobile, "status": "rejected"}))
    row["firstEnrollment"] = auto
    requests.insert_one(row)
    return jsonify(requestId=row["_id"], code=row["code"], status="pending", autoApprove=auto)


def _list_devices():
    scope = _admin_scope()
    if scope is None:
        return jsonify(error="Forbidden"), 403
    items = []
    approved = {device["requestId"]: device for device in
                _db()["campaign_devices"].find({**scope, "status": "approved"})}
    for row in _db()["campaign_device_requests"].find(scope, {"secret": 0}).sort("requestedAt", -1):
        if row["status"] == "pending" and _fresh(row.get("expiresAt")):
            items.append(_public(row))
        elif row["status"] == "approved" and row["_id"] in approved:
            device = approved[row["_id"]]
            started = device.get("signedInAt")
            seen = device.get("lastSeenAt")
            active = bool(device.get("sessionToken") and
                          (not seen or _fresh(seen + app.permanent_session_lifetime)))
            items.append({**_public(row), "sessionActive": active,
                          "signedInAt": started.replace(tzinfo=timezone.utc).isoformat() if started else None,
                          "lastSeenAt": seen.replace(tzinfo=timezone.utc).isoformat() if seen else None})
    response = jsonify(items=items)
    response.cache_control.no_store = True
    return response


def _decide(request_id, action):
    scope = _admin_scope()
    if scope is None or not request.is_json:
        return jsonify(error="Forbidden"), 403
    row = _request_row(request_id)
    if not row or any(row.get(k) != v for k, v in scope.items()):
        return jsonify(error="Device request not found."), 404
    requests = _db()["campaign_device_requests"]
    devices = _db()["campaign_devices"]
    mobile = row["mobile"]
    audit = {"reviewedAt": _now(), "reviewedBy": session["user_id"]}
    if action == "revoke":
        message = _payload().get("message", "")
        if not isinstance(message, str) or len(message) > 500:
            return jsonify(error="Enter a message up to 500 characters."), 400
        message = message.strip()
        changed = devices.update_one(
            {"_id": mobile, "requestId": request_id, "status": "approved"},
            {"$set": {"status": "revoked", "sessionToken": None, "challenge": None,
                      "challengeUntil": None, "revocationMessage": message, **audit}})
        if not changed.matched_count:
            return jsonify(error="Device no longer active."), 409
        requests.update_one({"_id": request_id}, {"$set": {"status": "revoked", "secret": None,
                                                            "revocationMessage": message, **audit}})
        return jsonify(ok=True)
    return _review_pending(row, action, audit)


def _review_pending(row, action, audit, challenge=None):
    from .app import find_public_account_by_mobile
    request_id = row["_id"]
    mobile = row["mobile"]
    requests = _db()["campaign_device_requests"]
    devices = _db()["campaign_devices"]
    if action not in ("approve", "reject") or row["status"] != "pending" or not _fresh(row["expiresAt"]):
        return jsonify(error="Request no longer pending."), 409
    if action == "approve" and not _eligible(row):
        return jsonify(error="Registration or city is no longer active."), 403
    decision = {"status": "approved"} if action == "approve" else {"status": "rejected", "secret": None}
    match = {"_id": request_id, "status": "pending"}
    if challenge:
        match["challenge"] = challenge
    changed = requests.update_one(match,
                                  {"$set": {**decision, **audit}})
    if not changed.matched_count:
        return jsonify(error="Request already reviewed."), 409
    if action == "reject":
        return jsonify(ok=True)

    # Serialize replacements on the mobile key. An older pending request
    # cannot overwrite a device that was approved after it was submitted.
    previous = devices.find_one({"_id": mobile})
    existing = find_public_account_by_mobile(app.get_public_accounts_collection(), mobile)
    account_id = ObjectId()
    if (existing and normalize_public_mobile(existing.get("mobileNumber")) == mobile
            and str(existing.get("cityId")) == str(row["cityId"])):
        account_id = existing["_id"]
    elif previous and previous["cityId"] == row["cityId"]:
        account_id = previous["accountId"]
    update = {"status": "approved", "requestId": request_id, "accountId": account_id,
              "cityId": row["cityId"], "sessionToken": None,
              "signedInAt": None, "lastSeenAt": None, "revocationMessage": None,
              "challenge": challenge, "challengeUntil": row.get("challengeUntil") if challenge else None, **audit}
    try:
        if row["previousId"] is None:
            if previous:
                raise DuplicateKeyError("Newer approval")
            devices.insert_one({"_id": mobile, **update})
        else:
            replaced = devices.update_one({"_id": mobile, "requestId": row["previousId"]},
                                          {"$set": update})
            if not replaced.matched_count:
                raise DuplicateKeyError("Newer approval")
    except DuplicateKeyError:
        requests.update_one({"_id": request_id}, {"$set": {"status": "revoked", "secret": None}})
        return jsonify(error="A newer phone was approved. Request approval again."), 409
    requests.update_one({"_id": request_id}, {"$set": {"expiresAt": None}})
    if previous:
        requests.update_one({"_id": previous["requestId"]}, {"$set": {
            "status": "revoked", "secret": None, "expiresAt": _now() + timedelta(days=2)}})
    return jsonify(ok=True)


def _can_auto_approve(row):
    return (row.get("firstEnrollment") and _auto_enabled()
            and row["previousId"] is None and _fresh(row.get("expiresAt"))
            and not _db()["campaign_devices"].find_one({"_id": row["mobile"]}))


def _challenge():
    row = _request_row(_payload().get("requestId"))
    if not row:
        return jsonify(status="revoked")
    if row["status"] == "pending":
        if _can_auto_approve(row) and _eligible(row):
            challenge = secrets.token_hex(32)
            result = _db()["campaign_device_requests"].update_one(
                {"_id": row["_id"], "status": "pending"},
                {"$set": {"challenge": challenge, "challengeUntil": _now() + timedelta(seconds=90)}})
            if result.matched_count:
                return jsonify(status="firstEnrollment", challenge=challenge)
        return jsonify(status="pending" if _fresh(row.get("expiresAt")) else "rejected")
    if row["status"] == "rejected":
        return jsonify(status="rejected")
    if row["status"] == "revoked":
        return jsonify(status="revoked", message=row.get("revocationMessage") or "")
    if not _active(row) or not _eligible(row):
        return jsonify(status="revoked")
    challenge = secrets.token_hex(32)
    _db()["campaign_devices"].update_one(
        {"_id": row["mobile"], "requestId": row["_id"], "status": "approved"},
        {"$set": {"challenge": challenge, "challengeUntil": _now() + timedelta(seconds=90)}})
    return jsonify(status="approved", challenge=challenge)


def _login():
    from .app import build_public_session, serialize_public_account
    payload = _payload()
    row = _request_row(payload.get("requestId"))
    signature = _decode(payload.get("signature"))
    if (row and row["status"] == "pending" and signature and _can_auto_approve(row)
            and row.get("challenge") and _fresh(row.get("challengeUntil"))):
        challenge = row["challenge"]
        expected = hmac.digest(row["secret"], challenge.encode("ascii"), "sha256")
        if not hmac.compare_digest(expected, signature):
            return jsonify(error="Device could not be verified."), 403
        reviewed = _review_pending(row, "approve", {
            "reviewedAt": _now(), "reviewedBy": "automatic-first-device",
        }, challenge)
        if isinstance(reviewed, tuple):
            return reviewed
        row["status"] = "approved"
    device = _active(row) if row and row["status"] == "approved" else None
    if not device or not signature or not device.get("challenge") or not _fresh(device.get("challengeUntil")):
        return jsonify(error="Approval or a fresh challenge is required."), 403
    expected = hmac.digest(row["secret"], device["challenge"].encode("ascii"), "sha256")
    if not hmac.compare_digest(expected, signature) or not _eligible(row):
        return jsonify(error="Device or membership could not be verified."), 403

    token = secrets.token_urlsafe(32)
    now = _now()
    # Consuming the challenge and rotating the only accepted session are atomic.
    result = _db()["campaign_devices"].update_one({
        "_id": row["mobile"], "requestId": row["_id"], "status": "approved",
        "challenge": device["challenge"],
    }, {"$set": {"challenge": None, "sessionToken": token,
                 "signedInAt": now, "lastSeenAt": now}})
    if not result.matched_count:
        return jsonify(error="Request another challenge."), 409
    account = {"_id": device["accountId"], "mobileNumber": row["mobile"],
               "cityId": str(row["cityId"]), "cityName": row["cityName"],
               "accountType": "campaigner", "status": "pending"}
    build_public_session(account)
    session["campaignDevice"] = row["_id"]
    session["campaignToken"] = token
    app.session_interface.regenerate(session)
    return jsonify(ok=True, account=serialize_public_account(account), redirectTo="/campaign-manager")


def _guard_session():
    """Check on every protected request, including WhatsApp and family APIs."""
    if request.endpoint == "static" or not session.get("public_account_id"):
        return
    mobile = normalize_public_mobile(session.get("public_mobile"))
    if not mobile:
        return
    active = _db()["campaign_devices"].find_one({"_id": mobile})
    request_id = session.get("campaignDevice")
    if not active and not request_id:
        return
    valid = (active and active["status"] == "approved" and request_id
             and request_id == active["requestId"] and session.get("campaignToken")
             and session["campaignToken"] == active.get("sessionToken")
             and session.get("cityId") == str(active["cityId"])
             and session["public_account_id"] == str(active["accountId"]))
    if valid:
        row = _request_row(request_id)
        city = row and _eligible(row, for_profile=request.endpoint == "my_family_tree")
        valid = bool(city)
        if valid:
            g.approved_campaign_device = True
            # Session storage accepts strings. Mongo queries must preserve
            # the actual BSON type used by the approved registration.
            g.tenant_scope = scope_for_session(
                {**session, "cityId": row["registrationCityId"]}, None, city)
    if not valid:
        session.clear()
        if request.path.startswith("/api/") and not request.path.startswith("/api/public/device/"):
            if active and active.get("requestId") == request_id and active.get("status") == "revoked":
                return jsonify(status="revoked", message=active.get("revocationMessage") or "",
                               error="Device access revoked."), 401
            return jsonify(error="Sign in on the approved phone."), 401
    elif request.endpoint == "logout":
        _db()["campaign_devices"].update_one(
            {"_id": mobile, "requestId": request_id, "sessionToken": session["campaignToken"]},
            {"$set": {"sessionToken": None}})
    elif not active.get("lastSeenAt") or not _fresh(active["lastSeenAt"] + timedelta(seconds=30)):
        _db()["campaign_devices"].update_one(
            {"_id": mobile, "requestId": request_id, "sessionToken": session["campaignToken"]},
            {"$set": {"lastSeenAt": _now()}})


def _session_status():
    if not getattr(g, "approved_campaign_device", False):
        return jsonify(error="Sign in again"), 401
    return jsonify(ok=True)


def _prevent_alternate_login():
    # Existing web sign-in must not grant a second session to an enrolled
    # number, including after revocation. Leave unrelated signups alone.
    if request.endpoint == "whatsapp_login_status":
        login = _db()["wa_login_sessions"].find_one({"sessionId": request.view_args["session_id"]})
        mobile = normalize_public_mobile((login or {}).get("mobileNumber"))
    elif request.endpoint in ("request_public_otp", "resend_public_otp", "verify_public_otp",
                              "start_whatsapp_login", "start_whatsapp_login_qr"):
        mobile = normalize_public_mobile(_payload().get("mobileNumber"))
    else:
        return
    if not mobile:
        return
    if _db()["campaign_devices"].find_one({"_id": mobile}):
        return jsonify(error="Use your approved phone in MeraSamaj list."), 403
    # A registered campaigner cannot use an older app to skip first approval.
    # Leave the web registration workflow available for registrant accounts.
    if _member(mobile, None):
        from .app import find_public_account_by_mobile, read_default_account_type
        account = find_public_account_by_mobile(app.get_public_accounts_collection(), mobile)
        role = (account.get("accountType") if account else
                read_default_account_type(app.get_settings_collection()))
        if role == "campaigner":
            return jsonify(error="Request device approval in MeraSamaj list."), 403


def register(application):
    application.before_request(_guard_session)
    application.before_request(_prevent_alternate_login)
    application.get("/api/campaigns/device-session")(_session_status)
    application.post("/api/public/device/request")(_request_phone)
    application.post("/api/public/device/challenge")(_challenge)
    application.post("/api/public/device/login")(_login)
    application.get("/api/admin/campaign-devices")(_list_devices)
    application.route("/api/admin/campaign-devices/auto-approval", methods=["GET", "PUT"])(_auto_setting)
    application.post("/api/admin/campaign-devices/<request_id>/<action>")(_decide)
