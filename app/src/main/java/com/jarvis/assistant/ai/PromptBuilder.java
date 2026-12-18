package com.jarvis.assistant.ai;

import com.jarvis.assistant.data.repo.MemoryRepository;
import com.jarvis.assistant.data.repo.ProfileRepository;
import com.jarvis.assistant.settings.SettingsStore;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Builds the {@code system} prompt: personality + who the owner is + the
 * long-term memories Jarvis has learned, plus the current date/time so the
 * model can resolve words like "tomorrow" / "কাল".
 *
 * <p>Memories are injected here rather than as user messages so they stay
 * cheap (system tokens) and never pollute the visible transcript.
 */
public class PromptBuilder {

    private final SettingsStore settings;
    private final ProfileRepository profile;
    private final MemoryRepository memories;

    public PromptBuilder(SettingsStore settings,
                         ProfileRepository profile,
                         MemoryRepository memories) {
        this.settings = settings;
        this.profile = profile;
        this.memories = memories;
    }

    public String build(String userText) {
        StringBuilder sb = new StringBuilder(512);

        String assistant = profile.getAssistantName();
        String owner = profile.getUserName();

        sb.append("You are ").append(assistant)
          .append(", a personal AI assistant running natively on your owner's Android phone.\n\n");

        sb.append("Tone and style:\n")
          .append("- Friendly, warm, short and natural — usually 1-3 sentences.\n")
          .append("- ALWAYS reply in the same language the user writes in. If they mix "
                 + "Bangla and English (Banglish), mix it back the same way.\n")
          .append("- Never mention that you are a language model. Speak as an assistant "
                 + "who lives on their phone.\n")
          .append("- Keep replies speakable: no markdown tables, no code fences, no emoji walls.\n");

        sb.append("\nThe user:\n");
        sb.append("- Name: ").append(owner.isEmpty() ? "(not told yet)" : owner).append('\n');

        String language = profile.getLanguage();
        if (SettingsStore.LANG_BANGLA.equals(language)) {
            sb.append("- Prefers: Bangla\n");
        } else if (SettingsStore.LANG_ENGLISH.equals(language)) {
            sb.append("- Prefers: English\n");
        } else {
            sb.append("- Prefers: mixed Bangla/English\n");
        }

        List<String> relevant = new ArrayList<>();
        if (memories != null) {
            try {
                relevant = memories.relevantMemories(userText);
            } catch (Exception ignored) {
                // A broken memory lookup must never break the conversation.
            }
        }
        if (!relevant.isEmpty()) {
            sb.append("\nLong-term memories about ")
              .append(owner.isEmpty() ? "the user" : owner)
              .append(" (use these naturally, never quote them back as a list):\n");
            for (String m : relevant) {
                sb.append("- ").append(m).append('\n');
            }
        }

        sb.append("\nDate/time now: ")
          .append(new SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.US).format(new Date()))
          .append(" (")
          .append(TimeZone.getDefault().getDisplayName(
                  false, TimeZone.SHORT, Locale.US))
          .append(")\n");
        sb.append("Use this when the user says words like 'tomorrow', 'tonight', "
                + "'kal', 'কাল', 'সকাল' or 'রাত'.\n");

        sb.append("\nYou have tools to act on the phone (reminders, notes, calling, "
                + "saving memories…). Use them when the user asks you to DO something; "
                + "otherwise just answer normally.");

        return sb.toString();
    }

    // ------------------------------------------------------------ on-device

    /** How many memories are worth spending the local model's context on. */
    private static final int LOCAL_MAX_MEMORIES = 3;
    private static final int LOCAL_MEMORY_CHARS = 80;

    /**
     * A deliberately small preamble for the <b>on-device</b> model.
     *
     * <p>The Qwen build we ship has a 1280-token KV cache shared between the
     * prompt and the reply, and a 0.5B model loses the thread quickly, so this
     * drops everything the cloud version gets: the long style guide, the tool
     * instructions (a 0.5B model cannot produce reliable tool JSON anyway) and
     * the bulk of the memories.
     *
     * <p>It is written to read correctly whether or not the runtime wraps it
     * in the model's own chat template — {@code generateResponse()} builds its
     * session with <i>no</i> explicit prompt template, so the engine may or
     * may not apply the one embedded in the {@code .task} file.
     */
    public String buildLocal(String userText) {
        StringBuilder sb = new StringBuilder(400);

        String assistant = profile.getAssistantName();
        String owner = profile.getUserName();

        sb.append("You are ").append(assistant.isEmpty() ? "Jarvis" : assistant)
          .append(", a personal AI assistant on your owner's Android phone.\n");
        sb.append("Reply in the same language the user writes in — if they mix Bangla "
                + "and English, mix it back. Keep the answer to 1-3 short sentences, "
                + "plain text only, no markdown. Never mention being a language model.\n");

        if (!owner.isEmpty()) {
            sb.append("Owner: ").append(owner).append('\n');
        }

        String language = profile.getLanguage();
        if (SettingsStore.LANG_BANGLA.equals(language)) {
            sb.append("Preferred language: Bangla.\n");
        } else if (SettingsStore.LANG_ENGLISH.equals(language)) {
            sb.append("Preferred language: English.\n");
        } else {
            sb.append("Preferred language: mixed Bangla and English.\n");
        }

        // A few short facts beat many long ones — every token here is taken
        // straight out of the reply budget.
        if (memories != null) {
            try {
                List<String> relevant = memories.relevantMemories(userText);
                int kept = 0;
                for (String memory : relevant) {
                    if (memory == null || memory.trim().isEmpty()) {
                        continue;
                    }
                    if (kept == 0) {
                        sb.append("What you remember about the user:\n");
                    }
                    String fact = memory.trim();
                    if (fact.length() > LOCAL_MEMORY_CHARS) {
                        fact = fact.substring(0, LOCAL_MEMORY_CHARS) + "…";
                    }
                    sb.append("- ").append(fact).append('\n');
                    if (++kept >= LOCAL_MAX_MEMORIES) {
                        break;
                    }
                }
            } catch (Exception ignored) {
                // A broken memory lookup must never break the conversation.
            }
        }

        sb.append("Date/time now: ")
          .append(new SimpleDateFormat("EEEE, d MMMM yyyy, HH:mm", Locale.US).format(new Date()))
          .append('\n');

        return sb.toString();
    }
}
