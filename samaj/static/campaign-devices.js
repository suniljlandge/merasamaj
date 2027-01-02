(() => {
  "use strict";
  const endpoint = "/api/admin/campaign-devices";
  const list = document.querySelector("#devices-list");
  const template = document.querySelector("#device-row");
  const status = document.querySelector("#devices-status");
  const filter = document.querySelector("#devices-filter");
  const search = document.querySelector("#devices-search");
  const refresh = document.querySelector("#devices-refresh");
  let devices = [];
  let revision = 0;
  const dialog = document.querySelector("#devices-revoke");
  const message = document.querySelector("#revoke-message");
  const matches = (item, value) => value === "active" ? item.sessionActive : item.status === value;
  const labels = {active: "Signed in", approved: "All approved phones", pending: "Pending approval"};
  document.querySelector("#revoke-cancel").onclick = () => dialog.close();

  function render() {
    list.replaceChildren();
    document.querySelector("#devices-help").hidden = filter.value !== "pending";
    const term = search.value.trim().toLowerCase();
    for (const item of devices) {
      if (!matches(item, filter.value)) continue;
      const { name, mobileMasked, cityName, deviceName, memberType, code } = item;
      if (![name, mobileMasked, cityName].some(value => String(value || "").toLowerCase().includes(term))) continue;

      const row = template.content.firstElementChild.cloneNode(true);
      row.querySelector("[data-member]").textContent = name;
      const type = memberType === "family" ? "Family member" : "Member";
      row.querySelector("[data-details]").textContent = [type, mobileMasked, cityName].join(" · ");
      row.querySelector("[data-device]").textContent = deviceName;
      const date = new Date(item.requestedAt);
      if (!Number.isNaN(date.getTime())) row.querySelector("[data-date]").textContent = "Requested " + date.toLocaleString();

      const pending = item.status === "pending";
      const approve = row.querySelector("[data-approve]");
      const deny = row.querySelector("[data-deny]");
      if (pending) {
        row.querySelector("[data-code]").textContent = code ? "Code " + code : "Code unavailable";
        approve.disabled = !code;
        approve.onclick = () => decide(item, "approve");
      } else {
        row.querySelector("[data-code]").textContent = item.sessionActive ? "Signed in" : "Signed out";
        const when = row.querySelector("[data-date]");
        when.textContent = "";
        if (item.sessionActive && item.signedInAt) {
          when.append("Signed in " + new Date(item.signedInAt).toLocaleString(), document.createElement("br"));
        }
        when.append(item.lastSeenAt ? "Last active " + new Date(item.lastSeenAt).toLocaleString() : "No recent activity recorded");
        approve.remove();
      }
      deny.textContent = pending ? "Reject" : "Revoke";
      deny.onclick = () => decide(item, pending ? "reject" : "revoke");
      list.append(row);
    }
    if (!list.childElementCount) {
      list.textContent = term ? "No matching devices." :
        filter.value === "pending" ? "No requests awaiting approval." : filter.value === "active" ? "No signed-in devices." : "No approved phones.";
    }
  }

  async function request(path, options) {
    const response = await fetch(path, { cache: "no-store", ...options });
    if (!response.headers.get("content-type")?.includes("application/json")) {
      throw new Error("Could not load device approvals. Refresh the page and sign in again.");
    }
    const data = await response.json();
    if (!response.ok) throw new Error(data.error || "Device request failed. Refresh and try again.");
    return data;
  }

  async function decide(item, action) {
    const identity = [item.name, item.mobileMasked, item.cityName, item.deviceName].join(" · ");
    const url = endpoint + "/" + encodeURIComponent(item.requestId) + "/" + action;
    if (action === "revoke") {
      document.querySelector("#revoke-identity").textContent = identity;
      message.value = "";
      document.querySelector("#devices-revoke-form").onsubmit = event => {
        event.preventDefault();
        dialog.close();
        update(url, {message: message.value.trim()});
      };
      dialog.showModal();
      message.focus();
      return;
    }
    const prompts = {
      approve: "Have you verified this member and matched code " + item.code +
        " on their phone? Approving replaces the previous phone and ends the current session.",
      reject: "Reject this request? The currently approved phone will keep its access.",
    };
    if (!window.confirm(identity + "\n\n" + prompts[action])) return;
    await update(url);
  }

  async function update(actionPath, payload = {}, quiet = false) {
    const current = ++revision;
    if (!quiet) {
      refresh.disabled = filter.disabled = search.disabled = true;
      list.replaceChildren();
      status.textContent = actionPath ? "Updating device…" : "Loading devices…";
    }
    try {
      if (actionPath) {
        await request(actionPath, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        });
      }
      const data = await request(endpoint);
      if (current !== revision || dialog.open) return;
      devices = data.items;
      for (const option of filter.options) {
        const count = devices.filter(item => matches(item, option.value)).length;
        option.textContent = labels[option.value] + " (" + count + ")";
      }
      render();
      status.textContent = actionPath ? "Device updated." : "";
      filter.disabled = search.disabled = false;
    } catch (error) {
      if (current !== revision) return;
      status.textContent = error.message;
    } finally {
      if (current === revision) refresh.disabled = false;
    }
  }

  const toggle = document.querySelector("#auto-approval");
  const policyStatus = document.querySelector("#auto-approval-status");
  async function syncPolicy(save = false) {
    if (!toggle || toggle.dataset.busy) return;
    toggle.dataset.busy = "true";
    toggle.disabled = true;
    const enabled = toggle.getAttribute("aria-checked") !== "true";
    if (save) policyStatus.textContent = "Saving…";
    try {
      const data = await request(endpoint + "/auto-approval", save ? {
        method: "PUT",
        headers: {"Content-Type": "application/json"},
        body: JSON.stringify({enabled}),
      } : {});
      toggle.setAttribute("aria-checked", String(data.enabled));
      toggle.querySelector("b").textContent = data.enabled ? "On" : "Off";
      policyStatus.textContent = save ? "Saved for all cities." : "";
      toggle.disabled = false;
    } catch (error) {
      toggle.querySelector("b").textContent = "—";
      policyStatus.textContent = "Could not confirm the setting. Tap Refresh to reload.";
    } finally {
      delete toggle.dataset.busy;
    }
  }
  if (toggle) toggle.onclick = () => syncPolicy(true);
  refresh.onclick = () => { update(); syncPolicy(); };
  filter.onchange = search.oninput = render;
  window.setInterval(() => {
    if (!document.hidden && !dialog.open && !refresh.disabled && !list.contains(document.activeElement)) {
      update(null, {}, true);
    }
  }, 60000);
  syncPolicy();
  update();
})();
