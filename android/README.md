# MeraSamaj list

Version 2.7 is a native Android client for Android 8.0 and newer. Java views
use the existing Flask JSON APIs at https://samaj.fly.dev over HTTPS. The
server handles authentication, permissions, registered members, pricing,
campaigns and reports. An internet connection is required. Install
`output/android/MeraSamaj-list-2.7.apk` over the previous version.
Native interface updates require a new APK.

## Device approval

Use **Super Admin → Campaigner devices and sessions → Auto-approve first device**
to allow first enrollment without OTP or admin review in all active cities.
Changes are saved immediately. The server uses AUTO_APPROVE_FIRST_DEVICE
only until the first dashboard change. Turn it off to require manual approval. This switch
does not revoke existing approvals. The server checks a device key but
cannot verify SIM ownership from a submitted phone number. A modified
client could claim another member's number before their first enrollment.

Deploy the matching backend, templates and static assets before distributing
the APK. The server creates the device collections and indexes when MongoDB
initializes. Restrict database and backup access because enrollment records
contain secret keys. Serve the application over HTTPS.

1. Choose the city on the household registration. Tap **Choose SIM number**
   and allow Phone access. Pick the registered Indian number from the active
   SIMs or eSIMs. A single readable SIM is selected automatically. Tap
   **Continue**. Only the selected number is submitted. Eligible first
   phones sign in automatically when the switch is enabled. Follow the
   remaining steps for requests that need admin review.
   If Android cannot read the number, check with your carrier and retry.
   Manual entry is unavailable. Existing approvals still use the device key.
   The Call for approval footer opens the phone dialer from registration or the waiting
   screen. The caller confirms the call, even if one-tap member calls are on.
2. A city admin opens User Management → Campaigner devices and sessions → Pending approval.
   A super admin can also manage all cities in the Super Admin dashboard.
   Verify the person's identity in person or by calling the registered number
   independently. Match the six digits shown on the phone before approving.
   The code is for comparison only. No OTP is sent. Requests expire in 48 hours.
3. Tap Check approval on the phone. Subsequent launches sign in directly
   unless biometric unlock is enabled or the user signed out.

One mobile number has one approved installation and one active session.
The dashboard shows approved member phones, sign-in time and last activity.
Signed in means the session is current. A phone may be offline. Use Revoke
to end access and optionally leave a message of up to 500 characters. Android
2.7 checks when the app returns to the foreground and every minute while
open. Offline members see the notice when they next connect. This is an
in-app message, not a push notification.
People sharing a number share this identity. Approval of a new phone
replaces the old one. Revoke ends access on the next server request.
Rejecting a pending request leaves the current phone active. The server
rechecks membership and city status when processing protected requests.
Previously displayed information is not remotely erased.

Signing out keeps approval but requires tapping Sign in to return.
For a lost phone, revoke it in the admin dashboard. Forgetting the device,
clearing app data or reinstalling requires fresh approval. Registered
campaigners use the Android approval flow. Enrolled numbers cannot use
the old OTP or WhatsApp login paths. Staff can sign in with passwords on the website.

## Using the app

On an approved member phone, open **My family tree & details** from Home.
Tap **My details** to see your own registration information, even if another
person is the head of your family. Staff password accounts have no linked
household. Deploy the matching backend for the new `/api/family-tree/me` route.

Use the top language button for English, Marathi or Hindi. Tap the search
bar to type a name, city or number, or use the microphone. Phone search
accepts a full number or its last four digits. For one minute after loading
the directory, the app can preview matching names, locations and last four
digits from memory. Wait for the server to finish checking other family
members before adding a searched person to a group. Tap the speaker to hear the member’s
name, address and location. Tap Family to see the
connected tree. Drag to move, pinch or tap + and − to zoom, and tap Fit
to see the whole tree. Tap a name for details or to listen.

- **Add to group** saves a member to a named group. Call, WhatsApp,
  Family and Add to group sit together in the directory.
- **Groups** opens the saved groups. Tap a group to see its members and
  phone numbers. Tick several members and use Remove to remove them from
  that group. Add member opens a picker that shows members outside the group.
- **Start campaign** sends to one complete group after the message review.
  The server rejects missing or duplicate numbers before charging or sending.
  Existing campaigns and reports remain available in campaign history.

Full phone numbers are visible in the Android app after approved device
sign-in. Staff password accounts can tap a masked number to reveal one
contact at a time. The website continues to mask numbers.

Review recipients and the message preview before confirming a campaign.
For interrupted sends, check history before retrying.

More has font size, dark mode, history, WhatsApp pairing, optional biometric
unlock on supported Android 9+ devices and sign-out. The phone must have a
speech recognizer and suitable voice installed for speech features. Direct
WhatsApp chats use the installed WhatsApp or Business app independently of
campaign pairing. Review the data access notice before linking WhatsApp.

Call opens the dialer by default. More → Enable one-tap calls asks for the
Phone permission. Once enabled, Call now immediately places the call.
Favourite and group identifiers stay in app-private preferences on this
phone per account. Selections last for the
session. Android Keystore protects the device key and optional biometric
unlock. Sign-out removes the session.

Deploy the accompanying samaj/app.py changes for staff campaign history
and accurate per-member reports for new linked WhatsApp sends. Existing
historical reports are unchanged. No database migration is required.

## Build on Windows

Use PowerShell 7.2+, JDK 21, Android SDK Platform 35 and Build Tools 35.0.0.
Set JAVA_HOME and ANDROID_HOME if the paths differ from the script defaults.
From the project root run:

    ./android/build.ps1

The script compiles the app with the Android SDK, aligns and signs it, then
verifies the APK. It copies the verified release into
`samaj/downloads/MeraSamaj-list.apk`. Include that file with the Flask
deployment. The public **Download Android App** link on `/login` serves
it at `/download/android`. The web server does not build the Android app.

## Signing and updates

The first release uses the private key at
%USERPROFILE%\.android\merasamaj-list\release.p12. The password in
password.dpapi is protected by Windows for the current account on this PC.
Back up the key and its password securely in a private vault. Copying the
DPAPI file alone does not let another computer decrypt it. Never distribute
the key, its password or the signing folder.

Use -CreateSigningKey only for a new app identity. Existing installations
require the original key and package name dev.merasamaj.list. Increment
versionCode and versionName in AndroidManifest.xml for a new release.
The build script reads the version from that file.

## Smoke check

Install the APK on a test phone. Verify member registration, device approval,
campaign access, member search, family-tree navigation and Back. Use a test
account to check the media picker and logout. Avoid sending real messages
or initiating payments during testing.
