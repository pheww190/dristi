# Dristi

**An assistant that doesn't just answer — it acts.**

Dristi is a bring-your-own-key (BYOK) Android assistant built on Sarvam AI.
You give it a key. It gives you a phone that listens.

> **Status: early preview.** The APK in this repo is a test build. Live voice chat is coming.

## What is Dristi?

A pocket-sized AI that works where you are — on your device, with your key, on your terms.

- **Bring your own key.** Your Sarvam API key lives on your phone, in your settings. Never in this repo.
- **It acts, not just answers.** The model can call a tool layer on your device: alarms, timers,
  notifications, volume, Do Not Disturb, contacts, call log, SMS, system settings.
- **You decide what it may do.** Two layers of permission: the Android permission, and a finer-grained
  tool permission under it. Turn "Read SMS" off while "Write SMS" stays on. Nothing runs without your consent.
- **A thinking assistant.** You can watch it reason, and see every tool call it makes.

## What's coming

We're not going to spoil it. But it involves a camera, a microphone, your documents, and a schedule.

- **Live chat** — talk to it out loud, and it talks back. *Coming next.*
- **Lively** — vision and voice.
- **Scheduled tasks** — tasks that run while you're not looking.
- **Offline tasks** — the ones that don't need the internet.

Stay tuned.

## Screenshots

| Permissions | Chat with tools |
|---|---|
| ![Permissions](docs/screenshots/permissions.png) | ![Chat with tools](docs/screenshots/chat-tools.png) |

| Reasoning + answer | The tool list |
|---|---|
| ![Reasoning](docs/screenshots/chat-thought.png) | ![Tool list](docs/screenshots/chat-tool-list.png) |

## Try the test APK

The current test build is at [`android/buildcache/app-debug.apk`](android/buildcache/app-debug.apk).

1. Download the APK to an Android phone (Android 10 or newer).
2. Install it (allow "install unknown apps" for your browser / file manager).
3. Open Dristi → **Settings → Profile → API key** and paste your Sarvam API key.
4. Open **Permissions** and switch on the tool permissions you want the assistant to use.
   Turn on the matching Android permission when prompted.
5. Start chatting.

Notes:

- It is a debug build. Expect rough edges.
- The key is stored on the device only. `allowBackup=false` — it never leaves your phone.
- Tools only run when their tool permission is on.

## How it's built

- Kotlin + Jetpack Compose (Material 3), single `:app` module
- Room (chat history) · DataStore (settings, tool permissions) · Ktor (chat completions)
- Model: `sarvam-105b` via the Sarvam OpenAI-compatible endpoint
- No backend. Your key talks to Sarvam directly.

## Privacy

- No account, no server of ours, no analytics.
- Your API key and your chats stay on your device.
