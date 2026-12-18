package com.jarvis.assistant.ui.chat;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.jarvis.assistant.R;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.command.CommandRouter;
import com.jarvis.assistant.databinding.ActivityMainBinding;
import com.jarvis.assistant.data.repo.ProfileRepository;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.settings.SettingsStore;
import com.jarvis.assistant.ui.onboarding.OnboardingActivity;
import com.jarvis.assistant.ui.settings.SettingsActivity;
import com.jarvis.assistant.ui.memory.MemoriesActivity;
import com.jarvis.assistant.ui.history.HistoryActivity;
import com.jarvis.assistant.ui.notes.NotesActivity;
import com.jarvis.assistant.ui.briefing.BriefingActivity;
import com.jarvis.assistant.ui.access.AccessActivity;
import com.jarvis.assistant.ui.CrashScreen;
import com.jarvis.assistant.util.NetworkMonitor;
import com.jarvis.assistant.util.StartupLog;
import com.jarvis.assistant.voice.TtsManager;
import com.jarvis.assistant.voice.VoiceManager;

/**
 * The main chat screen: transcript (RecyclerView), text input and the big
 * mic button.
 *
 * <p>Flow: mic → SpeechRecognizer → final text → {@link ChatViewModel#send}
 * → Claude API → bubble + TextToSpeech.
 */
public class MainActivity extends AppCompatActivity
        implements VoiceManager.Listener, TtsManager.Callback {

    private ActivityMainBinding binding;
    private ChatViewModel viewModel;
    private ChatAdapter adapter;
    private VoiceManager voice;
    private TtsManager tts;
    private SettingsStore settings;
    private ProfileRepository profile;

    /** Offline phone commands (torch, volume, call, SMS, …). */
    private CommandRouter commandRouter;

    /** The sentence waiting for a permission answer, so we can re-run it. */
    private String pendingCommandText;

    /** Friendly, one-time explanation before the system permission dialog. */
    private boolean micRationaleShown;

    private final ActivityResultLauncher<String> micPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        if (granted) {
                            startListeningNow();
                        } else {
                            showMessage(getString(R.string.perm_mic_denied));
                        }
                    });

    /**
     * Runtime permission needed by a local command. On grant we re-run the
     * exact sentence the user spoke, so they never have to repeat themselves.
     */
    private final ActivityResultLauncher<String> commandPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                    granted -> {
                        String text = pendingCommandText;
                        pendingCommandText = null;
                        if (text == null) {
                            return;
                        }
                        if (granted) {
                            submit(text);
                        } else {
                            showSpeakingError(getString(R.string.perm_command_denied));
                        }
                    });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StartupLog.line(this, "MainActivity.onCreate entered");
        try {
            onCreateSafe(savedInstanceState);
            StartupLog.line(this, "MainActivity ready");
        } catch (Throwable t) {
            // Report instead of flashing: this screen IS the bug report.
            StartupLog.line(this, "MainActivity CRASH:\n" + Log.getStackTraceString(t));
            CrashScreen.show(this, t);
        }
    }

    /** The real startup path, isolated so a failure can be reported. */
    private void onCreateSafe(Bundle savedInstanceState) {
        // First run: nothing about the owner is known yet.
        if (!ServiceLocator.get().settings().isOnboarded()) {
            StartupLog.line(this, "first run, going to onboarding");
            startActivity(new Intent(this, OnboardingActivity.class));
            finish();
            return;
        }

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setSupportActionBar(binding.toolbar);

        settings = ServiceLocator.get().settings();
        profile = ServiceLocator.get().profile();
        tts = ServiceLocator.get().tts();

        adapter = new ChatAdapter();
        RecyclerView recycler = binding.recyclerChat;
        recycler.setAdapter(adapter);
        recycler.setLayoutManager(new LinearLayoutManager(this,
                LinearLayoutManager.VERTICAL, false));

        viewModel = new ViewModelProvider(this).get(ChatViewModel.class);

        voice = new VoiceManager(this, profile, this);
        commandRouter = new CommandRouter();

        wireUi();
        observe();
        tts.setCallback(this);
    }

    // ---------------------------------------------------------------- wiring

    private void wireUi() {
        binding.btnSend.setOnClickListener(v -> submit(binding.inputMessage.getText()));

        binding.inputMessage.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submit(binding.inputMessage.getText());
                return true;
            }
            return false;
        });

        binding.btnMic.setOnClickListener(v -> onMicPressed());

        // Shown only while a reply is being read aloud. Cutting the speech
        // off must not cancel the reply itself — the text is already on
        // screen, only the audio goes away.
        binding.btnStopSpeak.setOnClickListener(v -> tts.stop());
    }

    private void observe() {
        viewModel.getItems().observe(this, list -> {
            adapter.submit(list);
            binding.txtEmpty.setVisibility(
                    list == null || list.isEmpty() ? View.VISIBLE : View.GONE);
            scrollToBottom();
        });

        viewModel.getStatus().observe(this, status -> {
            if (status == null || status.isEmpty()) {
                binding.txtStatus.setVisibility(View.GONE);
            } else {
                binding.txtStatus.setText(status);
                binding.txtStatus.setVisibility(View.VISIBLE);
            }
        });

        viewModel.getError().observe(this, message -> {
            if (message != null && !message.isEmpty()) {
                showSpeakingError(message);
                viewModel.acknowledgeError();
            }
        });

        viewModel.getBusy().observe(this, busy -> {
            // The mic is always tappable, but the send button greys out so the
            // user can't stack up requests accidentally.
            binding.btnSend.setEnabled(!Boolean.TRUE.equals(busy));
        });
    }

    private void scrollToBottom() {
        binding.recyclerChat.post(() -> {
            int count = adapter.getItemCount();
            if (count > 0) {
                binding.recyclerChat.smoothScrollToPosition(count - 1);
            }
        });
    }

    // ------------------------------------------------------------- messaging

    /** @param text raw text from the keyboard or from speech */
    private void submit(CharSequence text) {
        if (text == null) {
            return;
        }
        String message = text.toString().trim();
        if (message.isEmpty()) {
            return;
        }
        binding.inputMessage.setText("");

        // 1) Local, offline phone commands first. They need neither an API
        //    key nor the internet, so they are checked before either of them.
        CommandResult local = commandRouter.route(this, message);
        if (local != null) {
            if (local.requiredPermission != null) {
                // The handler knows the command but needs a permission first.
                pendingCommandText = message;
                showSpeakingError(local.reply);
                commandPermission.launch(local.requiredPermission);
            } else {
                viewModel.appendLocal(message, local.reply);
                tts.speak(local.reply);
            }
            return;
        }

        // 2) Everything else goes to the AI. Which engine that is depends on
        //    the provider chosen in Settings.
        if (settings.isLocalProvider()) {
            // Local mode: no API key and no internet required. The only thing
            // it can't do without is the model file itself.
            if (!ServiceLocator.get().localModels()
                    .isDownloaded(settings.getLocalModelUrl())) {
                showSpeakingError(getString(R.string.err_local_model_missing));
                openSettings();
                return;
            }
            viewModel.send(message);
            return;
        }
        if (!settings.hasApiKey()) {
            showSpeakingError(getString(R.string.err_no_key));
            openSettings();
            return;
        }
        if (!NetworkMonitor.isOnline(this)) {
            showSpeakingError(getString(R.string.err_no_internet));
            return;
        }
        viewModel.send(message);
    }

    // ---------------------------------------------------------------- voice

    private void onMicPressed() {
        if (voice.isListening()) {
            voice.stopListening();
            return;
        }
        // Never let the assistant talk over its own recognition.
        tts.stop();

        boolean granted = ContextCompat.checkSelfPermission(this,
                android.Manifest.permission.RECORD_AUDIO)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;

        if (granted) {
            startListeningNow();
            return;
        }

        if (!micRationaleShown && shouldShowRequestPermissionRationale(
                android.Manifest.permission.RECORD_AUDIO)) {
            micRationaleShown = true;
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.perm_mic_title)
                    .setMessage(R.string.perm_mic_rationale)
                    .setPositiveButton(R.string.perm_allow,
                            (d, w) -> micPermission.launch(
                                    android.Manifest.permission.RECORD_AUDIO))
                    .setNegativeButton(R.string.perm_not_now, null)
                    .show();
        } else {
            micPermission.launch(android.Manifest.permission.RECORD_AUDIO);
        }
    }

    private void startListeningNow() {
        binding.inputMessage.clearFocus();
        voice.startListening();
    }

    @Override
    public void onListeningStateChanged(boolean listening) {
        binding.btnMic.setContentDescription(
                getString(listening ? R.string.btn_mic_stop : R.string.btn_mic));
        // Bright primary while listening, soft container tint when idle.
        binding.btnMic.setBackgroundTintList(ContextCompat.getColorStateList(this,
                listening ? R.color.jarvis_primary : R.color.jarvis_primary_container));
        binding.btnMic.setImageTintList(ContextCompat.getColorStateList(this,
                listening ? R.color.jarvis_on_primary : R.color.jarvis_on_surface));
        if (listening) {
            binding.txtStatus.setText(R.string.chat_listening);
            binding.txtStatus.setVisibility(View.VISIBLE);
        }
    }

    @Override
    public void onPartialResult(String text) {
        binding.inputMessage.setText(text);
        binding.inputMessage.setSelection(text.length());
    }

    @Override
    public void onFinalResult(String text) {
        binding.inputMessage.setText("");
        submit(text);
    }

    @Override
    public void onError(int errorCode, String friendlyMessage) {
        if (errorCode != android.speech.SpeechRecognizer.ERROR_NO_MATCH
                && errorCode != android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
            showSpeakingError(friendlyMessage);
        } else {
            // Silence/timeouts are normal — don't lecture the user.
            showMessage(friendlyMessage);
        }
    }

    // ------------------------------------------------------------------ TTS

    @Override
    public void onVoiceAvailability(boolean available, boolean usedFallback) {
        if (!settings.isTtsEnabled()) {
            return;
        }
        if (!available) {
            showMessage(getString(R.string.tts_lang_missing));
        } else if (usedFallback && profile.getLanguage().equals(SettingsStore.LANG_BANGLA)) {
            showMessage(getString(R.string.tts_lang_missing));
        }
    }

    /**
     * Reveals the stop button for exactly as long as Jarvis is talking.
     * Always on the main thread ({@link TtsManager} hops there for us), and
     * safe to call before {@code binding} exists — the very first run can
     * bounce to onboarding before the chat screen is built.
     */
    @Override
    public void onSpeakingChanged(boolean speaking) {
        if (binding == null) {
            return;
        }
        binding.btnStopSpeak.setVisibility(speaking ? View.VISIBLE : View.GONE);
    }

    // -------------------------------------------------------------- feedback

    private void showSpeakingError(String message) {
        showMessage(message);
        tts.speak(message);
    }

    private void showMessage(String message) {
        if (message == null || message.isEmpty()) {
            return;
        }
        Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------------ menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_settings) {
            openSettings();
            return true;
        }
        if (id == R.id.action_memories) {
            startActivity(new Intent(this, MemoriesActivity.class));
            return true;
        }
        if (id == R.id.action_history) {
            startActivity(new Intent(this, HistoryActivity.class));
            return true;
        }
        if (id == R.id.action_notes) {
            startActivity(new Intent(this, NotesActivity.class));
            return true;
        }
        if (id == R.id.action_briefing) {
            startActivity(new Intent(this, BriefingActivity.class));
            return true;
        }
        if (id == R.id.action_access) {
            startActivity(new Intent(this, AccessActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    @Override
    protected void onResume() {
        super.onResume();
        try {
            // The user may have changed language/model/key while in Settings.
            // `tts` is only assigned once the chat screen is fully built — on
            // the very first run onCreate returns early to hand over to the
            // onboarding screen, so it can still be null here.
            if (tts != null) {
                tts.refresh();
            }
        } catch (Throwable t) {
            StartupLog.line(this, "MainActivity.onResume CRASH:\n"
                    + Log.getStackTraceString(t));
            CrashScreen.show(this, t);
        }
    }

    @Override
    protected void onDestroy() {
        if (voice != null) {
            voice.destroy();
        }
        if (tts != null) {
            tts.setCallback(null);
        }
        super.onDestroy();
    }
}
