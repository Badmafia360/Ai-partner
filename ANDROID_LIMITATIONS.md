# Android limitations

Things Jarvis **cannot** do on Android, why, and what it does instead. This
list is deliberately blunt — no assistant can honestly promise more.

## 1. No true wake word / always-listening

* **Why:** a background microphone without a foreground service is killed by
  the system; Android 12+ also restricts mic access for background apps, and
  Play Store policies reject always-on listening without a clear use case.
* **Instead:** tap the mic button (it listens until you stop or go silent).
  A `wake_word_enabled` preference exists for a future foreground-service
  implementation, but the current build does **not** keep the mic open.

## 2. No push notifications from "the cloud"

* **Why:** Firebase/FCM was explicitly excluded (no backend, no Google
  dependency) — and FCM would be pointless without a server to send from.
* **Instead:** reminders are `AlarmManager` alarms that fire a local
  notification. Everything is scheduled on the device.

## 3. Alarms can be late, or die entirely

* **Exact alarms:** Android 12+ requires `SCHEDULE_EXACT_ALARM`; the user can
  revoke it in *Settings → Alarms & reminders*. If revoked (or if the OEM
  battery manager interferes) Jarvis silently falls back to an **inexact**
  alarm — a reminder may fire minutes late.
* **Force-stop:** if the user force-stops the app, Android cancels all its
  alarms and they only come back after the next boot/update (handled by
  `BootReceiver`) or when the app is opened again.
* **Aggressive battery optimisation** (Xiaomi, Huawei, Oppo, Samsung
  "sleeping apps") can delay or drop alarms and background broadcasts.
  *Fix in device settings: exclude Jarvis from battery optimisation.*
* **Reboot:** alarms are gone after a reboot; `BootReceiver` re-arms them
  from Room, but a reminder whose time passed while the phone was off is
  lost.

## 4. SMS sending has hard rules

* Sending SMS **silently** (no app UI) is blocked from API 19 onward for
  third-party apps in many regions; the message goes through the default SMS
  path and may require the SMS permission grant to stay valid.
* No SMS can be sent without the user's `SEND_SMS` grant, and carriers still
  charge for it. No delivery receipts are exposed to third-party apps.

## 5. Phone control is limited

* Jarvis can place a call (`ACTION_CALL`) but cannot **hang up**, answer, or
  read call logs — those are system/privileged APIs.
* It cannot read or send WhatsApp/Telegram messages directly: WhatsApp has
  no public intent for "send this text to X" without its SDK/WhatsApp
  Business API. Jarvis opens the chat **pre-filled** via `wa.me` and the user
  taps send.
* Media control (play/pause/next) only works through whatever music app
  handles `INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH`; there is no reliable
  cross-app "pause" API.
* No control of other apps' internals, no root. In-app automation is a
  narrow, opt-in slice of this — see §15.

## 6. Notifications can only be read with explicit opt-in

* Android requires the user to enable **Notification access** for the app in
  *Settings → Notification access* and to confirm Android's own dialog.
  There is no way around it, and Jarvis does not try.
* Notifications posted **before** access was granted are not logged.
* Ongoing/low-priority notifications without a title or text are skipped.

## 7. Accessibility service: what it is allowed to do

* It exposes global actions (back, home, recents, quick settings,
  notifications, lock on API 28+, injected scroll gestures).
* Since v1.0.5 it is **also** configured with `canRetrieveWindowContent`,
  `FLAG_REPORT_VIEW_IDS` and `canPerformGestures`, which is what makes the
  spoken job in §15 possible at all. The trade-off is described there:
  the service *can* read a screen, but only ever reads one while a job is
  running, and every event outside a job is dropped unread.
* Android requires the user to enable it manually in *Settings →
  Accessibility*, and some OEMs list it under a separate "Downloaded
  services" section.

## 8. Voice recognition quality

* `SpeechRecognizer` depends on the **device's** speech service (usually
  Google's). If it's missing or the language pack isn't installed, recognition
  fails — Jarvis shows a friendly message and typing still works.
* It stops after silence, is confused by loud rooms, and needs the internet
  on most devices (Google's recognizer is server-based).
* Bangla recognition quality depends entirely on the OEM/Google models
  installed; Jarvis cannot improve that.

## 9. Text-to-speech quality

* Voices come from the installed TTS engines. If the Bangla (or other)
  voice isn't installed, Jarvis says so once and replies in text only.

## 10. Weather and calendar

* Weather uses **Open-Meteo** (keyless, no GPS): you type a city once.
  There is no location permission, so it can't tell "here" automatically, and
  the free endpoint can be rate-limited or offline.
* Calendar events need the `READ_CALENDAR` runtime permission; without it the
  briefing simply omits them. All-day events and calendars that don't sync
  to the device don't show up.

## 11. No background AI

* Claude is only called while you are interacting with the app. There is no
  background agent, no scheduled autonomous actions, no widget-driven
  requests — that would need a foreground service and would burn battery and
  API quota.

## 12. Storage & process limits

* Room data is wiped if the user clears app storage or the OS kills it under
  extreme pressure (no auto backup: `allowBackup=false` on purpose).
* The transcript sent to the API is capped at the last ~20 messages to bound
  token cost, so very old context is not visible to the model (the *memories*
  table is the durable substitute).
* The optional local model occupies **~547 MB** in private app storage. It is
  not part of the APK; it is deleted by *Delete model* and by *Delete all
  data*, but a phone that is genuinely out of space will refuse the download.

## 13. Permissions the user can revoke at any time

Every runtime permission can be revoked in system settings at any moment.
Jarvis re-checks before each action and, if something is missing, explains
why it needs it and opens the right page rather than failing silently.

## 14. The on-device model

Switching Settings → *AI provider* to **Local model** trades the network for
real constraints. Be aware of all of them:

* **Tiny context window.** The shipped `Qwen2.5-0.5B-Instruct_…_ekv1280.task`
  has a **1280-token KV cache** shared between the prompt *and* the reply.
  Jarvis therefore replays only the last **4 messages** (300 characters each)
  and caps replies at **512 tokens**, and clamps the whole prompt to 2000
  characters. Bangla tokenises roughly twice as badly as English, so a Bangla
  conversation will lose older context sooner than an English one.
* **No tool calling.** The Claude path runs an Anthropic tool-use loop
  (`set_reminder`, `save_memory`, `create_note`, `open_app`, `call_contact`,
  `send_sms`). A 0.5B model cannot be relied on to produce well-formed tool
  JSON, so that loop is switched off in local mode. Those *actions* are still
  reachable through the **offline command router**, which is matched before
  either engine — "set an alarm for 7", "torch on", "call mom", "note: …"
  keep working. What you lose is the model deciding on its own to save a
  memory or create a note mid-conversation.
* **Speed and quality.** Expect a few seconds per reply and a model that is
  confidently wrong sometimes. It is a 0.5B model; treat it as an offline
  fallback, not a replacement for Claude.
* **Memory.** The weights are mmap'd and stay resident while local mode is
  on — several hundred MB. The app releases them when you switch back to
  Claude, delete the model, or use *Delete all data*.
* **Unsupported processors.** Only `arm64-v8a` and `armeabi-v7a` are shipped.
  On anything else (x86 emulator, some Chromebooks) the native library will
  not load; Jarvis reports that in plain words instead of crashing.
* **Download needs the network, inference does not.** Only the one-off 547 MB
  fetch requires connectivity — and it is `https://` only.

## 15. In-app automation ("open X and do Y")

Added in v1.0.5. It is the most capable phone-control feature in the app and
therefore the one with the most boundaries. All of them are deliberate.

**What it can do**

* Launch any installed app by name (English or Bangla alias, or the launcher
  label itself).
* Wait until that app is genuinely the foreground window, then place text in
  its first text field and press a control identified by label or resource id
  ("Send", "Search", "পাঠান", …).
* Three shapes: `type …` (leaves the text unsent), `send/post …` (also presses
  Send), `search for …` (reveals the search box if it is hidden, types, then
  presses Search).

**What it will not do**

* **It will not pick a person inside an arbitrary app.** Only WhatsApp has a
  public deep link that addresses a contact by phone number and prefills the
  box (`https://wa.me/<number>?text=…`), so only WhatsApp gets an end-to-end
  send. In any other app Jarvis opens the app and says plainly that it cannot
  choose the conversation — it will not type into whichever chat happens to be
  on screen.
* **It does not read the screen outside a job.** Events are forwarded to the
  task runner only while `AppTaskRunner.isActive()` is true, i.e. for the few
  seconds of one explicitly spoken job. Every other event is dropped unread.
  There is no "describe this page" and no background scraping.
* **It gives up rather than guess.** A task is a fixed retry loop with an
  18-second deadline. If no text field appears it says so; if the text went in
  but no Send button exists it says *that* instead and tells you the message is
  already in the box. It never clicks an arbitrary control to see what happens.

**Where it breaks down**

* **App-specific layouts are not modelled.** Steps look for a label or a view
  id, not for a bespoke script per app. Apps whose compose box is behind a
  non-standard affordance, or whose Send button is an icon with no text or
  content description, may not be found — the honest failure message tells you
  how far it got.
* **Multi-step choreography stops here.** No scrolling to find an item, no
  login, no dialogs, no CAPTCHA, no confirmation prompts inside the target
  app.
* **The Accessibility service must be enabled manually**, and some OEMs file
  it under "Downloaded services". Jarvis opens the settings page and explains
  why rather than failing silently.
* **OEM power managers can kill the service.** If a job reports it could not
  reach the app at all, check that the service is still on.
* **It only works for one job at a time.** Starting a new job cancels the one
  in flight.
