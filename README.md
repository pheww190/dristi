# Dristi

**An assistant that doesn't just answer — it acts.**
**Unleash the full power of Sarvam's indigenous models — on your phone.**

Dristi is a bring-your-own-key (BYOK) Android assistant built on Sarvam AI.
You give it a key. It gives you a phone that listens.

**Website:** [anandk2662.github.io/dristi](https://anandk2662.github.io/dristi/)

> **Status: early preview.** The APK in this repo is a test build.

## What is Dristi?

- **Bring your own key.** Your Sarvam API key lives on your phone, in your settings.
- **It acts, not just answers.** The model can call a tool layer on your device: alarms, timers,
  notifications, volume, Do Not Disturb, contacts, call log, SMS, system settings.
- **You decide what it may do.** Fine-grained permissions, and nothing runs without your consent.
- **A thinking assistant.** You can watch it reason, and see every tool call it makes.

## What's here

- [x] **Live chat** — talk to it, it talks back
- [x] **Lively** — camera and mic
- [x] **Scheduled tasks** — runs on its own
- [x] **Offline tasks** — no network needed
- [x] **Documents** — read, extract, answer

## What's coming

- [ ] **Notes & reminders** — with timed notifications
- [ ] **Calendar events** — read and create
- [ ] **Isolated shell container** — maybe

We'll leave the rest as a surprise.

## Screenshots

| Permissions | Chat with tools |
|---|---|
| ![Permissions](docs/screenshots/permissions.png) | ![Chat with tools](docs/screenshots/chat-tools.png) |

| Reasoning + answer | The tool list |
|---|---|
| ![Reasoning](docs/screenshots/chat-thought.png) | ![Tool list](docs/screenshots/chat-tool-list.png) |

## Try the test APK

The current test build is at [`android/buildcache/app-debug.apk`](android/buildcache/app-debug.apk).

**Install with adb (recommended).** Google's Play Protect will warn about a browser-downloaded APK as an
"unsafe app". Skip that by installing over USB:

```bash
adb install -r android/buildcache/app-debug.apk
```

Or install it from the phone (allow "install unknown apps" for your browser / file manager).

1. Download the APK to an Android phone (Android 10 or newer).
2. Install it — via adb (above), or on the phone with "install unknown apps" allowed.
3. Open Dristi → **Settings → Profile → API key** and paste your Sarvam API key.
4. Open **Permissions** and switch on the tool permissions you want the assistant to use.
   Turn on the matching Android permission when prompted.
5. Start chatting.

Notes:

- It is a debug build. Expect rough edges.
- The key is stored on the device only. `allowBackup=false`. It is sent to Sarvam only, in the request header.
- Tools only run when their tool permission is on.

## How it's built

- Kotlin + Jetpack Compose (Material 3), single `:app` module
- Room (chat history) · DataStore (settings, tool permissions) · Ktor (chat completions)
- Models: `sarvam-105b` (chat) · `saaras:v4` (speech in) · `bulbul:v4-flash` / `bulbul:v3` (speech out) · `sarvam-vision-v1` (Document AI), via the Sarvam API
- No backend. Your key talks to Sarvam directly.

## Privacy

- No account, no server of ours, no analytics.
- Your API key and your chats stay on your device — and go to Sarvam, of course, when you ask it something.
