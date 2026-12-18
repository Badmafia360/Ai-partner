# Jarvis — a personal AI assistant for Android (pure Java)

Jarvis is a native Android app that talks to the Claude API **directly from
the phone** — no backend, no account, no Firebase, no analytics. Voice in,
voice out, long-term memory on device, plus offline phone control
(flashlight, volume, calls, SMS, reminders, notes, briefing).

It can also **run a small model entirely on the phone**: switch the AI
provider in Settings and Jarvis answers from an on-device
Qwen2.5-0.5B-Instruct — no API key, no internet, nothing sent anywhere.

Everything is written in **Java 17** — there is not a single `.kt` file and no
Kotlin Gradle plugin anywhere in the build (verified: `find app/src -name '*.kt'`
returns 0).

---

## Features

| Area | What works |
| --- | --- |
| **Chat** | Text + voice (SpeechRecognizer), RecyclerView transcript, replies read aloud (TTS) with a **stop button** shown while speaking, last ~20 messages sent as context, persisted locally |
| **AI** | Claude `POST /v1/messages` called directly, `x-api-key` stored in EncryptedSharedPreferences, configurable model & `max_tokens`, 60 s timeout, retries 429/5xx twice with backoff, clear messages for no-internet / 401 / 429 / 5xx / timeout / malformed JSON |
| **Local model** | Optional second provider: Settings → *AI provider* → **Local model**. Downloads **Qwen2.5-0.5B-Instruct (547 MB, `litert-community`)** once into `filesDir/models`, then answers fully offline — no key, no network. Cancel/resume-safe download with progress, delete button, custom `.task` URL field |
| **Tools** | On-device tool-calling loop: `set_reminder`, `save_memory`, `create_note`, `open_app`, `call_contact`, `send_sms` |
| **Offline commands** | Torch, volume, brightness, settings panels, alarms/timers, calls, SMS, WhatsApp, notes, web/search, music, app launch — matched **before** the network call |
| **App automation** | "open messenger and type I'm late" — launches the app, waits for it, fills the text field and presses Send/Search, reading that one app's view tree **only while the spoken job is running**. WhatsApp gets a true end-to-end send via a `wa.me` deep link |
| **Memory** | Room-backed long-term facts injected into the system prompt, searchable/deletable in *Memories* |
| **Onboarding** | First-run screen for name, language (Bangla / English / mixed) and the assistant's own name |
| **Reminders** | `AlarmManager` + `BroadcastReceiver`, reboot-safe, notification channel, exact alarms with an inexact fallback |
| **Briefing** | Weather (Open-Meteo, keyless, by city), next reminders, open to-dos, today's calendar events, and a "speak my briefing" button. A daily 08:00 notification opens it |
| **Notifications** | Opt-in `NotificationListenerService` keeps a local log so Jarvis can read your notifications back |
| **Accessibility** | Opt-in `AccessibilityService` for back / home / recents / lock / scroll, plus — only while an in-flight spoken job runs — reading the target app's buttons and text field. Every event outside a job is dropped unread |
| **Privacy** | One "delete all data" button wipes Room (profile, memories, chats, notes, reminders, notification log) *and* all preferences, and disarms every alarm |

Supported commands: **[SUPPORTED_COMMANDS.md](SUPPORTED_COMMANDS.md)**
Known Android restrictions: **[ANDROID_LIMITATIONS.md](ANDROID_LIMITATIONS.md)**

---

## Requirements

* JDK 17+ (the build here uses OpenJDK 21)
* Android SDK with `platforms;android-34` and `build-tools;34.0.0`
* Gradle 8.9 (wrapper included) + AGP 8.7.3
* A device/emulator running Android 8.0 (API 26) or newer
* An Anthropic API key

### Termux / non-x86 Linux note (the aapt2 problem)

AGP downloads Google's `aapt2`, which is an **x86_64** binary. On aarch64
Termux it cannot run, and Termux's own `aapt2` is too old (no `--namespace`).
The workaround used in this repo:

1. Extract Google's aapt2 from `aapt2-8.7.3-12006047-linux.jar`.
2. Put a Debian bookworm glibc sysroot in `~/aapt2work/sysroot`.
3. Create a wrapper script whose path **literally ends in `aapt2`**
   (AGP validates this) that runs `qemu-x86_64 -L sysroot <real-aapt2> "$@"`.
4. Point Gradle at it in `gradle.properties`:

   ```properties
   android.aapt2FromMavenOverride=/data/data/com.termux/files/home/aapt2work/bin/aapt2
   ```

If you build on a normal x86_64 machine none of that is needed — delete the
`android.aapt2FromMavenOverride` line and build normally.

---

## Build & install

```bash
cd apkbuild
./gradlew assembleDebug
```

Output: `app/build/outputs/apk/debug/app-debug.apk` (~29.6 MB).

> The APK is large because it now bundles MediaPipe's on-device inference
> engine (`libllm_inference_engine_jni.so`, ~21 MB after ABI filtering to
> `arm64-v8a` + `armeabi-v7a`). Before the local-model feature it was ~7 MB.

Install on a connected device/emulator:

```bash
$ANDROID_HOME/platform-tools/adb install -r app/build/outputs/apk/debug/app-debug.apk
# or, directly on the device (Termux):
pm install -r app/build/outputs/apk/debug/app-debug.apk
```

Release builds: `./gradlew assembleRelease` → `app-release.apk` (~26.9 MB),
signed with the project's `release.keystore` (alias `jarvis`). Use your own
keystore for anything you intend to publish — this one is local-only.

---

## First run

1. **Onboarding** — your name, your language, the assistant's name.
2. **Settings → API key** — paste the Anthropic key, optionally change the
   model (`claude-sonnet-5-5` by default) and `max_tokens` (1024). There is a
   **Test API key** button that makes one tiny request so you know it works.
3. **Settings → city** — used by the weather/briefing (no GPS, no location
   permission).
4. **Menu → Permissions** — an honest screen listing every permission, its
   current state, and a button that opens exactly the right system page.
   Nothing is requested at startup; asking during a conversation also works
   and Jarvis explains *why* first, in a friendly sentence.

---

## Local (on-device) model

Settings → **AI provider** picks which engine answers everything that isn't an
offline phone command:

| | Claude API *(default)* | Local model |
| --- | --- | --- |
| Needs | API key + internet | nothing (after the one download) |
| Quality | high | basic — a 0.5B model |
| Speed | network-bound | a few seconds per reply on a phone |
| Phone actions | tool-calling loop | offline command router only |
| Data sent | prompt to `api.anthropic.com` | **nothing ever leaves the device** |

**Setting it up**

1. Settings → *AI provider* → **Local model**.
2. Press **Download model** — one-off **547 MB**
   (`Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task` from the
   official, non-gated `litert-community` Hugging Face repo). Progress,
   **Cancel** and **Delete** are all there; the file lands in
   `filesDir/models`, which needs no storage permission and is invisible to
   other apps.
3. Send a message. The first reply is slower (the weights are loaded then);
   after that the engine stays resident until you leave local mode or delete
   the model.

**Custom model:** paste any `https://…/*.task` link in *Model link* and press
Download. Saving a new link deletes the model you already had, so storage
can't quietly fill up with orphans.

**Honest limits** (details in [ANDROID_LIMITATIONS.md](ANDROID_LIMITATIONS.md)):

* The shipped build has a **1280-token KV cache** shared between prompt and
  reply, so only the last **4 messages** are replayed (each capped at 300
  characters) and replies are capped at **512 tokens**.
* A 0.5B model cannot be trusted to emit Anthropic tool JSON, so
  `set_reminder` / `save_memory` / `call_contact` … are **not** available in
  local mode — but the *offline* command router still handles "set an alarm
  for 7", "torch on", "call mom" and the rest before the model is ever asked.
* It is genuinely small: expect short answers, occasional nonsense, and no
  deep reasoning. Claude remains the default for a reason.

**Dependencies:** `com.google.mediapipe:tasks-genai:0.10.27` — a **Java** API
with prebuilt native libraries, so no NDK, no CMake and no Kotlin source were
added. (LiteRT-LM, its successor, is Kotlin-only, which is why this one.)

---

## Project layout

```
app/src/main/java/com/jarvis/assistant/
├── ai/            Claude client, request/response models, ChatEngine (tool
│                  loop + retries), PromptBuilder, ToolRegistry
├── ai/tools/      set_reminder, save_memory, create_note, open_app,
│                  call_contact, send_sms  (all run on-device)
├── automation/    TaskParser (pure sentence parsing), AppResolver,
│                  AppTask/Step, AppTaskRunner (the retry state machine)
├── command/       CommandRouter + handlers (offline phone commands)
├── data/          Room entities, DAOs, AppDatabase, repositories, DataWiper
├── di/            ServiceLocator (manual DI — no Hilt, it needs KSP/KAPT)
├── localmodel/    LocalModelManager (HTTPS download / delete of the .task
│                  file) and LocalLlm (MediaPipe LlmInference wrapper)
├── reminder/      AlarmScheduler, receivers, NotificationHelper
├── service/       NotificationListenerService, AccessibilityService
├── settings/      EncryptedSharedPreferences wrapper
├── ui/            chat, onboarding, settings, memories, history, notes,
│                  briefing, access
├── util/          TextMatcher, TimeParser, ContactsLookup, NetworkMonitor
├── voice/         TtsManager, VoiceManager
└── weather/       WeatherClient (Open-Meteo, keyless)
```

Threading rules used throughout:

* Room is never touched on the main thread — repositories run on an
  `ExecutorService` and post results back with a `Handler`.
* In-memory mirrors (`MemoryRepository`, `NotificationLogRepository`,
  `ProfileRepository`) exist so the system prompt and read-back commands can
  be built on the main thread allocation-only.
* The AI call is a Retrofit `enqueue`; the tool loop runs on OkHttp's callback
  thread.

---

## Privacy

* No server of ours: the only outbound HTTPS endpoints are
  `api.anthropic.com` (your own key), `open-meteo.com` (city weather) and
  `huggingface.co` (a **one-off** model file download, only if you opt into
  the local model). In local mode afterwards, chat never touches the network.
* The downloaded model lives in `filesDir/models` — private app storage, no
  storage permission, unreadable by other apps, removed by *Delete model* or
  by *Delete all data*.
* `network_security_config` pins the app to **HTTPS only**; cleartext is
  disabled app-wide.
* No analytics, no crash reporting, no advertising IDs, no accounts.
* The Accessibility service **can** read a screen (v1.0.5 onward) but only
  ever reads one while a spoken job is in flight: outside a job every event
  is dropped before it is looked at. Nothing about what is on screen is
  stored — the runner keeps only its own step index.
* `android:allowBackup="false"` — nothing is exported through Android backup.
* The API key lives in **EncryptedSharedPreferences** and can be wiped with
  one button.

---

## Verification

```bash
find app/src -name '*.kt' | wc -l            # 0  — zero Kotlin sources
grep -rn "kotlin" --include=build.gradle .   # only comments explaining why not
```

* No `kotlin-android` plugin, no KSP/KAPT anywhere — Room runs on javac's
  `annotationProcessor`, DI is a hand-written `ServiceLocator`.
* Retrofit **2.9.0** and OkHttp **3.14.9** are pinned: they are the last
  pure-Java releases (Retrofit 2.10+/OkHttp 4+ are Kotlin and would add
  `kotlin-stdlib` on their own).
* Honest note: `kotlin-stdlib` and `kotlinx-coroutines` **do** appear in the
  final APK, but only as transitive dependencies of AndroidX (`room-runtime`,
  `lifecycle-*`, `security-crypto`). Nothing in this repository is written in
  Kotlin, and no Kotlin compiler runs during the build — the APK is produced
  by javac + aapt2 + d8 only.
