# Android companion architecture

The Android app is a thin, native client for the OpenMausBot instance running
on your computer. It is the same design as the iOS companion in
[`ios-companion.md`](ios-companion.md): the computer owns agent processes,
credentials, SQLite data, transcripts, and computers. The phone discovers or
is told how to reach that computer, pairs once, and then uses the same HTTP
and SSE contract through the restricted sidecar.

```text
 Android phone
   Compose UI + CompanionCore (Kotlin)
   bearer token in EncryptedSharedPreferences
            │
            │ HTTP + resumable SSE
            │ LAN or Tailscale
            ▼
 companion sidecar :8810
            │
            ▼
 OpenMausBot harness :8799
```

## What this port includes

- QR-first pairing with a short-lived credential, six-digit manual fallback,
  and explicit confirmation of the scanned computer.
- NSD discovery of `_openmausbot._tcp.` on the same LAN, plus manual address
  entry (including a Tailscale MagicDNS name).
- Bot and room roster, paged transcripts, sending, interruption, unread state.
- Approvals and questions, including narrow “always allow” grants.
- Resumable SSE, streamed reply text, reconnect hydration, and an opt-in
  live / cloud-desktop computer view.
- Markdown block splitting matching the iOS splitter.

It is foreground-only. There is no FCM delivery after the process is killed,
no voice mode, and no hosted relay.

## Source layout

```text
android/core/     models, HTTP, SSE parser, state fold — JVM, no Android APIs
android/app/      Compose UI, NSD, CameraX QR, encrypted token store
```

The merge gate for the Kotlin core is:

```sh
cd android && ./gradlew :core:test
```

Building the APK additionally needs the Android SDK:

```sh
cd android && ./gradlew :app:assembleDebug
```

End-to-end pairing, NSD, Tailscale, and approval delivery still require a
real phone pointed at a running desktop Companion sidecar.
