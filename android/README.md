# MeraSamaj list

Version 2.0 is a native Android client for Android 8.0 and newer. Java views
use the existing Flask JSON APIs at https://samaj.fly.dev over HTTPS. The
server handles authentication, permissions, registered members, pricing,
campaigns and reports. An internet connection is required. Install
`output/android/MeraSamaj-list-2.0.apk` over version 1 and sign in again.
Native interface updates require a new APK.

## Using the app

Use the top language button for English, Marathi or Hindi. Tap the search
bar to type a name, city or number, or use the microphone. Phone search
accepts a full number or its last four digits. Family opens a view grouped
by generation. List reviews selected recipients. Campaign lets you check
recipients and a message preview before confirming. For interrupted sends,
check history before retrying.

More has font size, dark mode, history, WhatsApp pairing, optional biometric
unlock on supported Android 9+ devices and sign-out. The phone must have a
speech recognizer and suitable voice installed for speech features. Direct
WhatsApp chats use the installed WhatsApp or Business app independently of
campaign pairing. Review the data access notice before linking WhatsApp.

Call opens the dialer by default. More → Enable one-tap calls asks for the
Phone permission. Once enabled, Call now immediately places the call.
Favourite and group identifiers stay in app-private preferences on this
phone per account. Recently viewed members and selections last for the
session. Biometric unlock protects a saved server session using Android
Keystore. Sign-out removes that session.

Deploy the accompanying samaj/app.py changes for staff campaign history
and accurate per-member reports for new linked WhatsApp sends. Existing
historical reports are unchanged. No database migration is required.

## Build on Windows

Use PowerShell 7.2+, JDK 21, Android SDK Platform 35 and Build Tools 35.0.0.
Set JAVA_HOME and ANDROID_HOME if the paths differ from the script defaults.
From the project root run:

    ./android/build.ps1

The script compiles the app with the Android SDK, aligns and signs it, then
verifies the APK. Share only the APK under output/android. No Gradle or
additional packages are needed.

## Signing and updates

The first release uses the private key at
%USERPROFILE%\.android\merasamaj-list\release.p12. The password in
password.dpapi is protected by Windows for the current account on this PC.
Back up the key and its password securely in a private vault. Copying the
DPAPI file alone does not let another computer decrypt it. Never distribute
the key, its password or the signing folder.

Use -CreateSigningKey only for a new app identity. Existing installations
require the original key and package name dev.merasamaj.list. Increment
versionCode and versionName in AndroidManifest.xml and update the output
filename in build.ps1 for a new release.

## Smoke check

Install the APK on a test phone. Verify mobile and staff login choices,
campaign access, member search, family-tree navigation and Back. Use a test
account to check the media picker and logout. Avoid sending real messages
or initiating payments during testing.
