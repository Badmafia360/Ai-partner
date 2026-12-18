# Supported commands

Two layers:

1. **Offline commands** — matched locally by `CommandRouter` *before* any
   network call. They work with no API key and no internet. Phrases are
   matched in English and Bangla (Banglish mixing is fine).
2. **AI tools** — the Claude model decides to call them; they also run
   entirely on the phone. *(Claude provider only.)*

Anything not listed here still works as plain conversation. With the Claude
provider it needs an internet connection and an API key; with the **local
model** provider it needs neither, once the model has been downloaded.

---

## 1. Offline commands

### Light & screen

| Command | Example phrases | Permission |
| --- | --- | --- |
| Flashlight on/off/toggle | "torch on", "flashlight off", "টর্চ জ্বালাও", "turn off the flashlight" | Camera (runtime) |
| Brightness | "brightness 40", "screen bright", "স্ক্রিন উজ্জ্বল করো" | "Modify system settings" (special access, opened for you) |

### Sound

| Command | Example phrases |
| --- | --- |
| Set volume | "volume 40", "set volume to 70" |
| Raise / lower | "volume up", "turn volume down", "ভলিউম কমাও" |
| Mute / unmute | "mute", "unmute" |
| Show level | "volume" |

### Calls, messages

| Command | Example phrases | Permission |
| --- | --- | --- |
| Call a contact | "call mom", "ring rafi", "ডায়াল করো বাবাকে" | Contacts + Phone (runtime) |
| Send an SMS | "text mom I'm late", "sms rafi 5 minutes", "বাবাকে মেসেজ পাঠাও" | Contacts + SMS (runtime) |
| Open a WhatsApp chat | "whatsapp mom I'm on the way", "whatsapp" | Contacts (runtime) |

### Time

| Command | Example phrases | Permission |
| --- | --- | --- |
| Jarvis reminder (notification) | "remind me to call mom at 7 pm", "remind me in 10 minutes", "আজ বিকাল ৫টায় মনে করিয়ে দাও" | Notifications (Android 13+) |
| Clock-app alarm | "set alarm for 7 am", "আলার্ম দাও ৭টায়" | none |
| Timer | "start a 10 minute timer", "টাইমার ৫ মিনিট" | none |
| Open the clock | "open alarm", "show timer" | none |

### Notes & day

| Command | Example phrases |
| --- | --- |
| Note | "take a note: buy milk", "note that the wifi password is 1234", "লিখে রাখো দুধ কিনতে হবে" |
| To-do | "add milk to my list", "todo: call the landlord" |
| Briefing | "brief me", "what's my day looking like", "আজকের ব্রিফিং" |

### Phone UI (needs the Accessibility service)

| Command | Example phrases |
| --- | --- |
| Back | "go back", "press back", "ফিরে যাও" |
| Home | "go home", "home screen" |
| Recent apps | "recent apps" |
| Lock screen | "turn off screen", "screen off", "লক কর" |
| Quick settings / notifications | "quick settings", "open notifications" |
| Scroll | "scroll down", "scroll up", "স্ক্রিল" |

If the service is off, Jarvis opens the system Accessibility page for you and
the same sentence works once it's enabled.

### Notifications (needs Notification access)

| Command | Example phrases |
| --- | --- |
| Read them back | "read my notifications", "any new notifications?", "কোন কোন নোটিফিকেশন এসেছে" |

Shows the last 12 hours (max 5 lines). If access is off, the system
notification-listener page is opened for you.

### Web, apps, music

| Command | Example phrases |
| --- | --- |
| Open a website | "open youtube.com", "go to github.com" |
| Web search | "google how to cook rice", "খুঁজে দেখো ঢাকার আবহাওয়া" |
| Launch an app | "open youtube", "launch chrome", "গুগল চালাও" |
| Play music | "play music", "গান চালাও" |

### App automation (needs the Accessibility service)

| Command | Example phrases |
| --- | --- |
| Open an app and type | "open messenger and type I'm late", "please open telegram and type Hello World" |
| Choose between apps | "open messenger or whatsapp and type I'm late" (first installed of the two wins) |
| Open and send a message | "open whatsapp and send hi to mom", "open messenger and message mom hi" |
| Type then send | "open messenger and type the report and send" — the trailing "and send" makes it a send, and is not typed into the message |
| Open and search | "open youtube and search for cats", "সার্চ করো বিড়াল ইউটিউব এ" |
| Type into an app already open | "type the report on messenger" |

Jarvis launches the app, waits until it is actually on screen, puts your words
in the text field, and — for `send` / `search` — presses the matching button.
`type` deliberately stops short of sending.

* **WhatsApp is special.** It is the one app where Jarvis can address a
  person, because `wa.me/<number>?text=…` opens that exact chat pre-filled; the
  only thing left to tap is Send. In any other app Jarvis opens it and asks
  you to pick the chat first — it will not type into whichever conversation
  happens to be showing.
* Every job times out after 18 seconds with a message saying how far it got
  (reached the app / found the field / found the button).
* See [ANDROID_LIMITATIONS.md §15](ANDROID_LIMITATIONS.md) for exactly what
  this will and will not do.

### Settings panels

"open wifi settings", "bluetooth settings", "sound settings", "display
settings", "battery settings", "location settings", "app settings",
"settings".

---

## 2. AI tools (called by the model, executed on the phone)

> **Claude API provider only.** In *Local model* mode this loop is switched
> off — a 0.5B model cannot be trusted to emit well-formed tool JSON. The
> actions themselves are still available through the offline router in
> section 1 ("set an alarm for 7", "torch on", "call mom", "note: …").

| Tool | Purpose | Guard |
| --- | --- | --- |
| `set_reminder` | Arm a local notification at a parsed time (`tomorrow 7 am`, `in 10 minutes`, `2026-12-01 18:30`) | `SCHEDULE_EXACT_ALARM` (falls back to inexact), `POST_NOTIFICATIONS` |
| `save_memory` | Store a long-term fact in Room (injected into future prompts) | none |
| `create_note` | Add a note or to-do to the Notes screen | none |
| `open_app` | Launch an installed app by name | none (launcher intents only) |
| `call_contact` | Dial a contact | `READ_CONTACTS`, `CALL_PHONE` — otherwise the model is told to ask you to repeat the request so the dialog appears |
| `send_sms` | Send a text | `READ_CONTACTS`, `SEND_SMS` — same behaviour |

## 3. Plain conversation

Everything else — questions, translation, writing help, explanations — goes to
the AI provider chosen in Settings:

**Claude API (default)** with:

* your name / language / assistant name (from onboarding),
* the current date and time (so "tomorrow" resolves correctly),
* the memories matched to your message,
* the last ~20 messages of transcript.

**Local model** with a deliberately smaller packet: a short personality
preamble, your name/language, the date, at most **3 memories**, and only the
last **4 messages** (300 characters each) — all clamped to 2000 characters
because the on-device model shares a 1280-token cache between prompt and
reply.

Example: *"what's the weather going to be like?"*, *"translate this to
English"*, *"remember that my locker code is 4417"*.
