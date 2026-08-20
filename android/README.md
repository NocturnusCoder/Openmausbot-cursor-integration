# OpenMausBot companion (Android)

Your bots keep running on the computer. This is the phone you watch them from,
answer their approvals on, and send them the next thing.

The computer stays the only machine that owns agent processes, credentials,
transcripts and computers. The phone owns nothing — it is a second client of the
same harness the desktop app talks to, through the restricted sidecar described in
[`docs/ios-companion.md`](../docs/ios-companion.md) and [`docs/android-companion.md`](../docs/android-companion.md).

The iOS app is the reference client. This Android app speaks the same HTTP/SSE
contract, folds the same frames, and keeps the same default-deny surface.

## Layout

```
android/
  core/     CompanionCore: models, SSE, HTTP, state fold (plain JVM, no Android)
  app/      Jetpack Compose UI, NSD discovery, camera QR, encrypted token store
```

## Building

The core needs a JDK 17+:

```sh
cd android
./gradlew :core:test
```

The app needs the Android SDK (`platforms;android-35` and `build-tools;35.0.0`):

```sh
cd android
./gradlew :app:assembleDebug
```

Open `android/` in Android Studio (Koala / API 35) if you would rather click Run.

## Pairing

1. On the computer, open **OpenMausBot → Settings → Companion** and start pairing.
2. On the phone, scan the QR, or enter the LAN / Tailscale address and the six-digit code.
3. Confirm the computer name. Scanning never auto-pairs.

The long-lived device token is stored in EncryptedSharedPreferences. Unpair from
Settings, or revoke the device on the computer.

## What the phone may and may not do

Same table as the iOS client: chat, approvals, rooms, interrupt, paged
transcripts, opt-in computer view. Not API keys, not pairing control, not the
Local VM.

## Tests

`./gradlew :core:test` ports the iOS CompanionCore suite against the same captured
fixtures in `core/src/test/resources/Fixtures/`. When the companion API changes,
regenerate those fixtures with `node scripts/capture-companion-fixtures.mjs` and
copy them into both `ios/Tests/CompanionCoreTests/Fixtures/` and
`android/core/src/test/resources/Fixtures/`.
