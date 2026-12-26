# Dristi

**An assistant that doesn't just answer — it acts.**
**Unleash the full power of Sarvam's indigenous models — on your phone.**

Dristi is a bring-your-own-key (BYOK) Android assistant built on Sarvam AI.
You give it a key. It gives you a phone that listens and acts.

**[Website](https://anandk2662.github.io/dristi/)** · **[Try the test APK](#try-the-test-apk)**

> **Status: early preview.** Test build, Android 10+.

---

## Screenshots

| Thought + reasoning | The model lists its tools |
|---|---|
| ![Thought](docs/screenshots/chat-thought.png) | ![Tool list](docs/screenshots/chat-tool-list.png) |

| "Here are the tools on your device" | Permissions — two layers |
|---|---|
| ![Chat tools](docs/screenshots/chat-tools.png) | ![Permissions](docs/screenshots/permissions.png) |

| Lively — listening (Kannada) | Lively — speaking (Kannada) |
|---|---|
| ![Lively listening](docs/screenshots/lively-kannada-listening.jpg) | ![Lively capabilities](docs/screenshots/lively-kannada-capabilities.jpg) |

| Lively — speaking (Telugu) | Lively — alarm set by voice (Telugu) |
|---|---|
| ![Lively Telugu](docs/screenshots/lively-telugu-speaking.jpg) | ![Lively alarm](docs/screenshots/lively-alarm-toast.jpg) |

## Website

Live at [anandk2662.github.io/dristi](https://anandk2662.github.io/dristi/).

| Home | Languages |
|---|---|
| ![Website home](docs/screenshots/website-hero.png) | ![Languages](docs/screenshots/website-languages.png) |

---

## What is Dristi?

- **Bring your own key.** Your Sarvam API key lives on your phone, in your settings.
- **It acts, not just answers.** 50 tools on your device — clock, system, notifications, contacts, SMS,
  notes, reminders, calendar, schedules and documents.
- **You decide what it may do.** Two layers of permission — Android, and fine-grained tool switches
  under it. Nothing runs without your consent.
- **A thinking assistant.** Watch it reason, and see every tool call's arguments, result and latency.
- **No backend.** Your key talks to Sarvam directly; chats, notes and documents stay on the device.

---

## Features

### Chat that acts

- Streaming chat on **`sarvam-105b`** with tool calling, Markdown rendering, and full conversation history
  (rename, delete, auto-title, search).
- **Thought + tool trace** on every reply — expand to see the reasoning, each tool's name,
  its JSON arguments, the result and the time it took.
- **50 device tools** (see [Tools](#tools)), each gated by its own permission switch.
- **Chat menu (⋮)** — *Files in this chat* and *Schedules from this chat*; **Continue in Lively**.
- **Attach** — `+` opens a sheet: camera, photo, or a document (PDF / image).

### Lively — live voice & camera

- Continuous voice conversation: **`saaras:v4`** realtime STT (auto language, VAD) →
  **`sarvam-105b-conversations`** → **`bulbul:v4-flash` / `bulbul:v3`** TTS.
- **Barge-in** (interrupt by speaking), live transcript, **Native / English-text** display toggle.
- **Audio or Audio + Video** — back camera preview.
- **Continue any chat in Lively** — Lively keeps that chat's context; it calls the
  **`chat_internals`** tool only when it needs the chat's past tools, schedules or documents.
- **Document capture** in Lively → Document AI.
- **Settings → Lively**: voice model, speaker + cached preview, auto-detect, output mode,
  pace / pitch / loudness / temperature, barge-in.

### Dictation in chat

- Mic press → one-shot dictation (Android / Google STT by default).
- Long-press → choose the engine: **Google / Android / Sarvam**.

### Tasks & schedules

- **Scheduled (AI) tasks** — one-time, daily, weekly or interval; run by WorkManager, survive reboots,
  notify with the result; the model can create them too.
- **Offline tasks** — a saved device action (tool + arguments) that runs with no network and no LLM,
  checked against an offline-tool allowlist.
- **On this device** — anything Dristi set on the device (alarm, timer, calendar event, reminder)
  is listed here until it fires, with Dismiss / Delete / Open Clock.
- **Notes & reminders** — notes with an optional timed reminder; the app notifies itself
  (Snooze / Done), fully offline.
- **Calendar** — list, search, create, update and delete events.

### Documents

- Pick a PDF or image (or capture in Lively) → **Sarvam Document AI** parses it → Markdown text.
- **Extract** structured fields with a JSON schema.
- Ask questions about a document inside chat — it stays with that chat.
- *Files in this chat* lists every document attached to the conversation.

### Permissions — two layers

- **Android permissions** (1:1 with the OS) and **tool permissions** (fine-grained, per capability)
  under them.
- Toggle ON → requests the Android permission if needed; OFF → the tool is blocked.
- **Origin-aware gate** — interactive chat is not gated; agent-originated calls (scheduled,
  triggered, tool calls from a task) are.
- **Confirmation** for state-changing tools.

### Privacy & security

- API key encrypted with **Android Keystore AES-256-GCM**; `allowBackup=false`; cleartext HTTP blocked;
  logs redact secrets.
- **No backend, no account, no analytics.**
- Chats, notes, documents and schedules live in Room / DataStore on the device.

### Everything else

- Dark-first Material 3 theme (pure black), System / Light / Dark.
- **Usage & credits** — local counters (voice turns, STT seconds, TTS characters), HTTP 402 warning,
  "Test connection".
- Settings: API key (show / copy), language, theme, tools, permissions, voice.

---

## Tools

50 tools, grouped:

| Group | Tools |
|---|---|
| Clock | `set_alarm`, `set_timer`, `get_next_alarm`, `get_device_time` |
| System | `set_dnd`, `set_volume`, `set_flashlight`, `set_ringer_mode`, `set_brightness`, `set_screen_timeout`, `set_auto_rotate`, `get_device_status`, `open_settings`, `open_settings_panel` |
| Notifications | `send_notification`, `list_notifications`, `dismiss_notification` |
| Contacts & comms | `search_contacts`, `read_call_log`, `read_sms`, `send_sms` |
| Notes & reminders | `create_note`, `list_notes`, `get_note`, `update_note`, `delete_note`, `set_note_reminder`, `clear_note_reminder`, `create_reminder`, `list_reminders`, `snooze_reminder`, `complete_reminder`, `delete_reminder` |
| Calendar | `list_events`, `search_events`, `create_event`, `update_event`, `delete_event` |
| Scheduled tasks | `create_scheduled_task`, `list_scheduled_tasks`, `delete_scheduled_task`, `run_scheduled_task_now`, `create_offline_task`, `list_offline_tasks`, `delete_offline_task`, `run_offline_task_now` |
| Documents | `list_documents`, `get_document`, `extract_document` |
| Chat | `chat_internals` |

---

## How it works

1. **Speak or type** in any Indian language — composer, one-shot dictation, or Lively.
2. **Transcribe** — `saaras:v4` realtime WebSocket with server VAD.
3. **Reason** — `sarvam-105b` with the conversation history and tool schemas.
4. **Check consent** — OS grant + tool switch + confirmation gate, then run the tool.
5. **Answer** — text on screen, and (in Lively) voice via `bulbul:v4-flash`.

---

## Try the test APK

The current test build is at [`android/buildcache/app2.7.apk`](android/buildcache/app2.7.apk).

**Install with adb (recommended).** Google's Play Protect will warn about a browser-downloaded APK as an
"unsafe app". Skip that by installing over USB:

```bash
adb install -r android/buildcache/app2.7.apk
```

Or install it from the phone (allow "install unknown apps" for your browser / file manager).

1. Download the APK to an Android phone (Android 10 or newer).
2. Install it — via adb (above), or on the phone with "install unknown apps" allowed.
3. Open Dristi → **Settings → Profile → API key** and paste your Sarvam API key.
4. Open **Permissions** and switch on the tool permissions you want the assistant to use.
   Turn on the matching Android permission when prompted.
5. Start chatting — or open **Lively** for a live voice conversation.

Notes:

- It is a debug build. Expect rough edges.
- The key is stored on the device only. `allowBackup=false`. It is sent to Sarvam only, in the request header.
- Tools only run when their tool permission is on.

---

## Build from source

```bash
cd android
./gradlew assembleDebug
```

Requires JDK 17+ and the Android SDK. The debug APK lands in `android/app/build/outputs/apk/debug/`.

## Tech stack

- Kotlin + Jetpack Compose (Material 3), single `:app` module
- Room (chat, notes, tasks, documents, voice previews) · DataStore (settings, tool permissions) · Ktor (HTTP/WebSocket)
- WorkManager (scheduled tasks, reminders), AlarmManager, NotificationListenerService, CalendarContract
- Models: `sarvam-105b` / `sarvam-105b-conversations` (chat) · `saaras:v4` (speech in) · `bulbul:v4-flash` / `bulbul:v3` (speech out) · `sarvam-vision-v1` (Document AI), via the Sarvam API
- No backend. Your key talks to Sarvam directly.

## Privacy

- No account, no server of ours, no analytics.
- Your API key and your chats stay on your device — and go to Sarvam, of course, when you ask it something.

---

## What's coming

- [ ] **Isolated shell container** — maybe
- [ ] More interactive productivity features — collecting ideas

We'll leave the rest as a surprise.

---

## Credits

Built with [Sarvam AI](https://sarvam.ai) models.
