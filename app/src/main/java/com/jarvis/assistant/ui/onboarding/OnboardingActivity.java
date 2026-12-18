package com.jarvis.assistant.ui.onboarding;

import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.jarvis.assistant.R;
import com.jarvis.assistant.data.entity.ProfileEntity;
import com.jarvis.assistant.databinding.ActivityOnboardingBinding;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.settings.SettingsStore;
import com.jarvis.assistant.ui.CrashScreen;
import com.jarvis.assistant.util.StartupLog;

/**
 * First-run setup. Asks three things and stores them in the Room
 * {@code profile} table:
 * <ol>
 *   <li>the owner's name</li>
 *   <li>preferred language (Bangla / English / mixed)</li>
 *   <li>the assistant's own name</li>
 * </ol>
 */
public class OnboardingActivity extends AppCompatActivity {

    private ActivityOnboardingBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StartupLog.line(this, "OnboardingActivity.onCreate entered");
        try {
            binding = ActivityOnboardingBinding.inflate(getLayoutInflater());
            setContentView(binding.getRoot());
            binding.btnStart.setOnClickListener(v -> start());
            StartupLog.line(this, "onboarding ready");
        } catch (Throwable t) {
            StartupLog.line(this, "Onboarding CRASH:\n" + Log.getStackTraceString(t));
            CrashScreen.show(this, t);
        }
    }

    private void start() {
        String name = text(binding.inputName.getText());
        if (name.isEmpty()) {
            binding.layoutName.setError(getString(R.string.err_name_required));
            binding.inputName.requestFocus();
            Toast.makeText(this, R.string.err_name_required, Toast.LENGTH_SHORT).show();
            return;
        }
        binding.layoutName.setError(null);

        ProfileEntity profile = new ProfileEntity();
        profile.userName = name;
        profile.createdAt = System.currentTimeMillis();

        int checked = binding.groupLanguage.getCheckedRadioButtonId();
        if (checked == R.id.radio_english) {
            profile.language = SettingsStore.LANG_ENGLISH;
        } else if (checked == R.id.radio_bangla) {
            profile.language = SettingsStore.LANG_BANGLA;
        } else {
            profile.language = SettingsStore.LANG_MIXED;
        }

        String assistant = text(binding.inputAssistant.getText());
        profile.assistantName = assistant.isEmpty() ? "Jarvis" : assistant;

        // Persist to Room (the cache inside ProfileRepository is updated first,
        // so the chat screen sees it immediately).
        ServiceLocator.get().profile().save(profile, null);
        ServiceLocator.get().settings().setOnboarded(true);

        // Make sure the TTS picks up the language straight away.
        ServiceLocator.get().tts().refresh();

        startActivity(new Intent(this, com.jarvis.assistant.ui.chat.MainActivity.class));
        finishAffinity();
    }

    private static String text(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }
}
