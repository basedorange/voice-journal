# Voice Journal

Personal voice diary for Android (Pixel). Record, auto-transcribe on device, edit.

## Install on your phone
1. On the phone, open the repo's **Releases** page and tap the latest `VoiceJournal.apk`.
2. Allow your browser to install unknown apps when Android asks.
3. Later builds install over the top; your entries stay.

Every push to `main` builds a new APK via GitHub Actions.

## Building your own copy
The APK is signed with a key stored encrypted in `app/keystore/journal.jks.enc`; CI unlocks it with the
`KEYSTORE_PASSPHRASE` secret. To build a fork, make your own keystore (`keytool -genkeypair -keystore
app/keystore/journal.jks -alias journal -keyalg RSA -validity 10000`), update the passwords in
`app/build.gradle.kts`, and encrypt it the same way (see `.github/workflows/build.yml`).
