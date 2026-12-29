# Dristi

**An assistant that doesn't just answer — it acts.**
**Unleash the full power of Sarvam's indigenous models — on your phone.**

Dristi is a bring-your-own-key (BYOK) Android assistant built on Sarvam AI.
You give it a key. It gives you a phone that listens and acts.

**[Website](https://anandk2662.github.io/dristi/)** · **[Install](#install)**

> **Status: early preview — v3.7.** Test build, Android 10+.

---

## Install

Dristi is a test APK. There are three ways onto Android 10+ — pick the one that fits you.

### 1. An emulator — the cleanest way

No cable, no Play Protect, no "unknown app" warnings. Make an Android 10+ virtual device, then drag the
APK onto the emulator window (or `adb install -r`).

The cost is setup: the emulator's mic and camera are virtual. Point the camera at the virtual scene
(Extended Controls → Camera) and route audio in from the host mic (Extended Controls → Microphone).
A few minutes of fiddling, and you have a sandbox where nothing you tap can touch your real phone.
**If you don't trust a test build yet, this is the way.**

### 2. adb — the best way if you're already a developer

Already have `adb` and USB debugging on? This is the fastest path, and the only one that skips every
warning:

```bash
adb install -r android/buildcache/apk5.3.apk
```

### 3. Straight from the browser — and Google's door

Download the APK, allow "install unknown apps" for your browser, tap Install — and then meet Google
Play Protect, which does not like this app. Dristi asks for SMS and notification-listener permissions
(that is how the SMS and notification tools work), and Play Protect's enhanced fraud protection blocks
any browser-downloaded APK that declares those — with no "Install anyway" button. Google is doing its
job; Dristi simply lives on the wrong side of that rule.

Two ways to knock politely, if you're sure:

1. **Play Store → profile icon → Play Protect → settings gear → turn off "Scan apps with Play Protect"**
   → install → turn it back on straight away.
2. If that doesn't lift it (on many phones the sensitive-permission rule is separate from the scanner),
   there is no third button — go back to option 1 or 2.

On Android 13+, notification access also needs **App info → ⋮ → Allow restricted settings**.

### After installing

1. Open Dristi → **Settings → Profile → API key** and paste your Sarvam API key.
2. Open **Permissions** and switch on the tool permissions you want the assistant to use.
   Turn on the matching Android permission when prompted.
3. Start chatting — or open **Lively** for a live voice conversation.

Notes:

- It is a debug build. Expect rough edges.
- The key is stored on the device only. `allowBackup=false`. It is sent to Sarvam only, in the request header.
- Tools only run when their tool permission is on.
- "Call me" needs a Voice Agents agent + number; "Deep work" needs a Cowork agent id — both in Settings.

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
- **It acts, not just answers.** 69 tools on your device — clock, system, notifications, contacts, SMS,
  notes, reminders, calendar, schedules, documents, translation, voice and more.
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
- **69 device tools** (see [Tools](#tools)), each gated by its own permission switch.
- **Prism router** — a fast `sarvam-prism` intent decision picks the intent and sends only the
  relevant tool schemas (falls back to all tools on any error).
- **Chat menu (⋮)** — *Files in this chat* and *Schedules from this chat*; **Continue in Lively**.
- **Per-chat model selector** — pick Sarvam 105B or a Token Factory model (the model list is fetched live),
  and it stays with that chat.
- **Attachments with preview** — Markdown, text and image attachments open in a preview; images are routed
  to a vision model when one is selected, or to **Sarvam Document AI** when its toggle is on.
- **Attach** — `+` opens a sheet: camera, photo, or a document (PDF / image).

### Lively — live voice, camera, screen

- Continuous voice conversation: **`saaras:v4`** realtime STT (auto language, VAD) →
  **`sarvam-105b-conversations`** → **`bulbul:v4-flash` / `bulbul:v3`** TTS.
- **Barge-in** (interrupt by speaking), live transcript, **Native / English-text** display toggle.
- **Voice, Camera, Screen Share, Photo** — camera preview, live screen capture, or a photo, analysed by
  **`gemma4` / `glm5.3-flash`** (Lively Vision).
- **Language lock** — pin the language (or stay on auto); the model can switch it by voice via the
  voice tools (`set_voice_language`, `set_voice_model`, `set_voice_speaker`, `get_voice_state`,
  `list_voice_models`), and per-chat voice settings override the global default.
- **Continue any chat in Lively** — Lively keeps that chat's context; it calls the
  **`chat_internals`** tool only when it needs the chat's past tools, schedules or documents.
- **Foreground service + keep-screen-on** — the session survives screen-off and backgrounding.
- **Document capture** in Lively → Document AI.
- **Settings → Lively**: voice model, speaker + cached preview, auto-detect, output mode,
  pace / pitch / loudness / temperature, barge-in, detection (object/document, MediaPipe/YOLO), crop.

### Dictation in chat

- Mic press → one-shot dictation. Long-press → pick the engine: **Android (on-device) / Google /
  Sarvam STT (`saaras:v4`) / Sarvam Dictate**.

### Translate

- **Mayura / Sarvam-Translate** — long-press a message → Translate; `translate_text` tool;
  **Document AI translate** for whole files; Lively English display text via Mayura.
- Works in chat, Lively (by voice), scheduled tasks and Notes.

### Tasks & schedules

- **Scheduled (AI) tasks** — one-time, daily, weekly or interval; run by WorkManager, survive reboots,
  notify with the result; the model can create them too.
- **Offline tasks** — a saved device action (tool + arguments) that runs with no network and no LLM,
  checked against an offline-tool allowlist.
- **On this device** — anything Dristi set on the device (alarm, timer, calendar event, reminder)
  is listed here until it fires, with Dismiss / Delete / Open Clock.
- **"Call me" task** — a scheduled task that places an outbound call and speaks the message
  (**Sarvam Voice Agents**; needs a configured agent + number).
- **"Deep work" task** — hands a brief to a **Cowork** agent (research, analysis) and saves the
  findings to Notes.
- **Notes & reminders** — notes with an optional timed reminder; the app notifies itself
  (Snooze / Done), fully offline.
- **Calendar** — list, search, create, update and delete events.

### Documents

- Pick a PDF or image (or capture in Lively) → **Sarvam Document AI** parses it → Markdown text.
- **Extract** structured fields with a JSON schema; **classify** and **split** documents;
  **translate** a document into another language.
- Ask questions about a document inside chat — it stays with that chat.
- *Files in this chat* lists every document attached to the conversation.

### Content Studio

- **Dub media** — share a video or voice note to Dristi → pick a language → dubbed audio
  (`dub_media` tool, `ACTION_SEND` share routing).
- **Instant voice cloning** — clone a voice and pick it as a TTS speaker ("My voice").

### Permissions — two layers

- **Android permissions** (1:1 with the OS) and **tool permissions** (fine-grained, per capability)
  under them — categories: Notifications, Clock, Notes, Calendar, System, Contacts, Voice, Services.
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

69 tools, grouped:

| Group | Tools |
|---|---|
| Clock | `set_alarm`, `show_alarms`, `dismiss_alarm`, `snooze_alarm`, `set_timer`, `show_timers`, `dismiss_timer`, `get_next_alarm`, `get_device_time` |
| System | `set_dnd`, `set_volume`, `set_flashlight`, `set_ringer_mode`, `set_brightness`, `set_screen_timeout`, `set_auto_rotate`, `get_device_status`, `open_settings`, `open_settings_panel` |
| Notifications | `send_notification`, `list_notifications`, `dismiss_notification` |
| Contacts & comms | `search_contacts`, `read_call_log`, `read_sms`, `send_sms` |
| Notes & reminders | `create_note`, `list_notes`, `get_note`, `update_note`, `delete_note`, `set_note_reminder`, `clear_note_reminder`, `create_reminder`, `list_reminders`, `snooze_reminder`, `complete_reminder`, `delete_reminder` |
| Calendar | `list_events`, `search_events`, `create_event`, `update_event`, `delete_event` |
| Scheduled tasks | `create_scheduled_task`, `list_scheduled_tasks`, `delete_scheduled_task`, `run_scheduled_task_now`, `create_offline_task`, `list_offline_tasks`, `delete_offline_task`, `run_offline_task_now` |
| Documents | `list_documents`, `get_document`, `extract_document`, `translate_document` |
| Translate | `translate_text` |
| Voice | `set_voice_language`, `get_voice_state`, `list_voice_models`, `set_voice_model`, `set_voice_speaker` |
| Vision | `see`, `read_text` |
| Audio | `speak`, `transcribe` |
| Media & work | `dub_media`, `call_me`, `deep_research` |
| Chat | `chat_internals` |

---

## How it works

1. **Speak or type** in any Indian language — composer, one-shot dictation, or Lively.
2. **Transcribe** — `saaras:v4` realtime WebSocket with server VAD (or Dictate in the mic).
3. **Route** — `sarvam-prism` picks the intent; only that intent's tool schemas are sent.
4. **Reason** — `sarvam-105b` with the conversation history and tool schemas.
5. **Check consent** — OS grant + tool switch + confirmation gate, then run the tool.
6. **Answer** — text on screen, and (in Lively) voice via `bulbul:v4-flash`.

---

## Sarvam products used

- **Sarvam 105B** — chat & Lively reasoning / tool calling (`sarvam-105b`, `sarvam-105b-conversations`)
- **Token Factory** — Lively Vision: `gemma4`, `glm5.3-flash` (camera, screen, photo)
- **Sarvam Prism** — fast intent router (`sarvam-prism`, `/v2/systemone`)
- **Saaras** — realtime STT (`saaras:v4`) and chat dictation
- **Bulbul** — streaming multilingual TTS (`bulbul:v4-flash`, `bulbul:v3`)
- **Dictate** — 4th dictation engine (`/v2/dictate`)
- **Mayura / Sarvam-Translate** — chat, Notes, Lively and document translation
- **Document AI** — parse, extract, classify, split, translate
- **Content Studio** — dubbing and Instant Voice Cloning
- **Voice Agents** — outbound "Call me" tasks
- **Cowork** — "Deep work" research tasks

---

## Build from source

```bash
cd android
./gradlew assembleDebug
```

Requires JDK 17+ and the Android SDK. The debug APK lands in `android/app/build/outputs/apk/debug/`.

## Tech stack

- Kotlin + Jetpack Compose (Material 3), single `:app` module
- Room (chat, notes, tasks, documents, voice previews) · DataStore (settings, tool permissions) · Ktor / OkHttp
- WorkManager (scheduled tasks, reminders), AlarmManager, NotificationListenerService, CalendarContract,
  MediaProjection (screen share), CameraX
- Models: `sarvam-105b` / `sarvam-105b-conversations` · `sarvam-prism` · `saaras:v4` ·
  `bulbul:v4-flash` / `bulbul:v3` · `mayura:v1` · `gemma4` / `glm5.3-flash` · Document AI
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
