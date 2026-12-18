package com.jarvis.assistant.ui.settings;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.jarvis.assistant.R;
import com.jarvis.assistant.ai.AiFailure;
import com.jarvis.assistant.ai.ApiModels;
import com.jarvis.assistant.ai.ClaudeApiClient;
import com.jarvis.assistant.databinding.ActivitySettingsBinding;
import com.jarvis.assistant.data.entity.ProfileEntity;
import com.jarvis.assistant.data.repo.ProfileRepository;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.localmodel.LocalModelManager;
import com.jarvis.assistant.settings.SettingsStore;

import java.io.File;
import java.util.Locale;

/**
 * Settings: AI provider (Claude API or the on-device model), API key, model,
 * max tokens, voice, language, city, profile and the destructive
 * "delete all data" action.
 *
 * <p>The API key never leaves this device except inside the
 * {@code x-api-key} header of requests to {@code api.anthropic.com}. The
 * local model never leaves the device at all — it is downloaded into
 * {@code filesDir/models} and read from there.
 *
 * <p>This activity is the {@link LocalModelManager.Listener} for model
 * downloads, and {@link #onDestroy()} detaches it so a background transfer
 * can outlive the screen safely.
 */
public class SettingsActivity extends AppCompatActivity
        implements LocalModelManager.Listener {

    private ActivitySettingsBinding binding;
    private SettingsStore settings;
    private ClaudeApiClient api;
    private ProfileRepository profile;
    private LocalModelManager models;

    /** Last download problem, shown until the next attempt clears it. */
    private String modelError;

    /** Last progress figures, so the status line survives a redraw. */
    private long progressDone;
    private long progressTotal;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        settings = ServiceLocator.get().settings();
        api = ServiceLocator.get().claude();
        profile = ServiceLocator.get().profile();
        models = ServiceLocator.get().localModels();

        loadIntoForm();
        wireButtons();
        wireProviderSwitch();
        wireModelButtons();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // A download started here may have kept running while we were away.
        models.attach(this);
        refreshModelState();
    }

    @Override
    protected void onDestroy() {
        // The transfer keeps going; only the callbacks stop.
        models.detach(this);
        super.onDestroy();
    }

    private void loadIntoForm() {
        binding.inputApiKey.setText(settings.getApiKey());
        binding.inputModel.setText(settings.getModel());
        binding.inputMaxTokens.setText(String.valueOf(settings.getMaxTokens()));
        binding.inputCity.setText(settings.getCity());
        binding.inputUserName.setText(profile.getUserName());
        binding.inputAssistantName.setText(profile.getAssistantName());
        binding.switchTts.setChecked(settings.isTtsEnabled());
        binding.inputModelUrl.setText(settings.getLocalModelUrl());

        String lang = profile.getLanguage();
        if (SettingsStore.LANG_ENGLISH.equals(lang)) {
            binding.radioEnglish.setChecked(true);
        } else if (SettingsStore.LANG_BANGLA.equals(lang)) {
            binding.radioBangla.setChecked(true);
        } else {
            binding.radioMixed.setChecked(true);
        }

        // Selecting a radio fires the provider listener, which reveals or
        // hides the local-model block and greys out the Claude-only fields.
        binding.radioClaude.setChecked(!settings.isLocalProvider());
        binding.radioLocal.setChecked(settings.isLocalProvider());
        applyProviderUi(settings.isLocalProvider());
        refreshModelState();
    }

    private void wireButtons() {
        binding.btnSave.setOnClickListener(v -> {
            saveToStore();
            Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show();
            finish();
        });

        binding.btnTestKey.setOnClickListener(v -> testApiKey());

        binding.btnDeleteAll.setOnClickListener(v -> confirmDeleteAll());
    }

    /** Reveals the local-model block and greys out Claude-only controls. */
    private void wireProviderSwitch() {
        binding.groupProvider.setOnCheckedChangeListener((group, checkedId) -> {
            boolean local = checkedId == R.id.radio_local;
            applyProviderUi(local);
            refreshModelState();
        });
    }

    private void applyProviderUi(boolean local) {
        binding.blockLocalModel.setVisibility(local ? View.VISIBLE : View.GONE);

        // Claude's settings are meaningless while the local model is in use,
        // so they are greyed out rather than hidden — nothing is lost.
        binding.layoutApiKey.setEnabled(!local);
        binding.inputApiKey.setEnabled(!local);
        binding.inputModel.setEnabled(!local);
        binding.inputMaxTokens.setEnabled(!local);
        binding.btnTestKey.setEnabled(!local);
        binding.txtTestResult.setEnabled(!local);
    }

    // ------------------------------------------------------- local model UI

    private void wireModelButtons() {
        binding.btnModelDownload.setOnClickListener(v -> {
            if (models.isDownloading()) {
                models.cancel();
                return;
            }
            String url = textOf(binding.inputModelUrl.getText());
            String problem = LocalModelManager.validate(url);
            if (problem != null) {
                showModelState(problem);
                return;
            }
            applyModelUrl(url);
            binding.inputModelUrl.setText(settings.getLocalModelUrl());
            modelError = null;
            models.download(settings.getLocalModelUrl(), this);
            refreshModelState();
        });

        binding.btnModelDelete.setOnClickListener(v -> new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.btn_model_delete)
                .setMessage(R.string.local_delete_message)
                .setPositiveButton(R.string.delete_all_confirm, (d, w) -> {
                    models.delete(settings.getLocalModelUrl());
                    // Free the weights straight away instead of leaving them
                    // mmap'd after the file is gone.
                    ServiceLocator.get().localLlm().closeAsync();
                    modelError = null;
                    refreshModelState();
                    Toast.makeText(this, R.string.toast_model_deleted,
                            Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show());
    }

    /**
     * Stores the model link. Changing it deletes the previously downloaded
     * file — otherwise a 547 MB orphan would sit in storage with no way to
     * reach it from the UI.
     */
    private void applyModelUrl(String newUrl) {
        String clean = emptyToDefault(newUrl, SettingsStore.DEFAULT_LOCAL_MODEL_URL);
        String previous = settings.getLocalModelUrl();
        if (clean.equals(previous)) {
            return;
        }
        models.delete(previous);
        ServiceLocator.get().localLlm().closeAsync();
        settings.setLocalModelUrl(clean);
    }

    /** Recomputes the status line, progress bar and button labels. */
    private void refreshModelState() {
        if (binding == null) {
            return;
        }
        String url = settings.getLocalModelUrl();
        boolean downloading = models.isDownloading();
        boolean have = models.isDownloaded(url);

        binding.progressModel.setVisibility(downloading ? View.VISIBLE : View.GONE);
        binding.txtModelProgress.setVisibility(downloading ? View.VISIBLE : View.GONE);
        binding.btnModelDownload.setText(downloading
                ? R.string.btn_model_cancel : R.string.btn_model_download);
        binding.btnModelDelete.setEnabled(have && !downloading);
        binding.inputModelUrl.setEnabled(!downloading);

        if (downloading) {
            showModelState(progressTotal > 0
                    ? getString(R.string.local_status_progress,
                    humanBytes(progressDone), humanBytes(progressTotal))
                    : notDownloadedText());
        } else if (modelError != null) {
            showModelState(getString(R.string.local_status_error, modelError));
        } else if (have) {
            showModelState(getString(R.string.local_status_ready,
                    humanBytes(models.sizeOf(url))));
        } else {
            showModelState(notDownloadedText());
        }
    }

    /**
     * "Not downloaded yet" — the 547 MB figure only applies to the model we
     * ship, so a custom link must not be given a made-up size.
     */
    private String notDownloadedText() {
        return SettingsStore.DEFAULT_LOCAL_MODEL_URL.equals(
                settings.getLocalModelUrl())
                ? getString(R.string.local_status_none)
                : getString(R.string.local_status_none_custom);
    }

    private void showModelState(String text) {
        binding.txtModelStatus.setText(text);
    }

    // ---------------------------------------------- LocalModelManager.Listener

    @Override
    public void onProgress(long downloadedBytes, long totalBytes) {
        if (binding == null) {
            return;
        }
        progressDone = downloadedBytes;
        progressTotal = totalBytes;
        binding.progressModel.setVisibility(View.VISIBLE);
        binding.txtModelProgress.setVisibility(View.VISIBLE);
        if (totalBytes > 0) {
            binding.progressModel.setIndeterminate(false);
            binding.progressModel.setMax(1000);
            binding.progressModel.setProgress((int)
                    Math.min(1000L, downloadedBytes * 1000L / totalBytes));
            binding.txtModelProgress.setText(getString(R.string.local_status_progress,
                    humanBytes(downloadedBytes), humanBytes(totalBytes)));
        } else {
            binding.progressModel.setIndeterminate(true);
            binding.txtModelProgress.setText(humanBytes(downloadedBytes));
        }
        showModelState(getString(R.string.local_status_progress,
                humanBytes(downloadedBytes),
                totalBytes > 0 ? humanBytes(totalBytes) : "?"));
    }

    @Override
    public void onDone(File file) {
        modelError = null;
        progressDone = 0L;
        progressTotal = 0L;
        refreshModelState();
        Toast.makeText(this, R.string.toast_model_ready, Toast.LENGTH_LONG).show();
    }

    @Override
    public void onError(String friendlyMessage) {
        modelError = friendlyMessage;
        progressDone = 0L;
        progressTotal = 0L;
        refreshModelState();
    }

    @Override
    public void onCancelled() {
        modelError = null;
        progressDone = 0L;
        progressTotal = 0L;
        refreshModelState();
    }

    // --------------------------------------------------------------- actions

    private void testApiKey() {
        // Test with the key currently in the field, not the saved one.
        saveToStore();

        binding.btnTestKey.setEnabled(false);
        binding.btnTestKey.setText(R.string.test_running);
        binding.txtTestResult.setVisibility(View.GONE);

        api.testApiKey(new ClaudeApiClient.ResponseCallback() {
            @Override
            public void onSuccess(ApiModels.MessageResponse response) {
                showTestResult(true, null);
            }

            @Override
            public void onFailure(AiFailure failure) {
                showTestResult(false, failure.detail);
            }
        });
    }

    private void showTestResult(boolean ok, String detail) {
        binding.btnTestKey.setEnabled(!settings.isLocalProvider());
        binding.btnTestKey.setText(R.string.btn_test_key);
        binding.txtTestResult.setVisibility(View.VISIBLE);
        binding.txtTestResult.setTextColor(ContextCompat.getColor(this,
                ok ? R.color.test_ok : R.color.test_fail));
        binding.txtTestResult.setText(ok
                ? getString(R.string.test_success)
                : getString(R.string.test_failed, detail == null ? "unknown" : detail));
    }

    private void confirmDeleteAll() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.delete_all_title)
                .setMessage(R.string.delete_all_message)
                .setPositiveButton(R.string.delete_all_confirm, (d, w) -> {
                    // Wipes Room (profile, memories, chats, notes, reminders,
                    // notification log) *and* every preference.
                    ServiceLocator.get().dataWiper().wipeAll(() -> {
                        // Drop the in-memory mirrors too, or the next prompt
                        // would still be built from erased data.
                        ServiceLocator.get().profile().reset();
                        ServiceLocator.get().memories().refresh();
                        ServiceLocator.get().tts().refresh();
                        // The model file was deleted by the wiper; release the
                        // weights it had mmap'd.
                        ServiceLocator.get().localLlm().closeAsync();
                        loadIntoForm();
                    });
                    Toast.makeText(this, R.string.toast_saved, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(R.string.delete_all_cancel, null)
                .show();
    }

    // --------------------------------------------------------------- saving

    /** Writes the current form values into EncryptedSharedPreferences. */
    private void saveToStore() {
        settings.setApiKey(textOf(binding.inputApiKey.getText()));
        settings.setModel(emptyToDefault(textOf(binding.inputModel.getText()),
                SettingsStore.DEFAULT_MODEL));
        try {
            settings.setMaxTokens(Integer.parseInt(
                    textOf(binding.inputMaxTokens.getText())));
        } catch (NumberFormatException ignored) {
            settings.setMaxTokens(SettingsStore.DEFAULT_MAX_TOKENS);
        }
        settings.setCity(emptyToDefault(textOf(binding.inputCity.getText()), "Dhaka"));
        settings.setTtsEnabled(binding.switchTts.isChecked());

        // --- AI provider + on-device model link ---
        applyModelUrl(textOf(binding.inputModelUrl.getText()));
        boolean local = binding.groupProvider.getCheckedRadioButtonId()
                == R.id.radio_local;
        settings.setAiProvider(local
                ? SettingsStore.PROVIDER_LOCAL : SettingsStore.PROVIDER_CLAUDE);
        if (!local) {
            // Stop paying for resident weights the moment local mode is off.
            ServiceLocator.get().localLlm().closeAsync();
        }

        // Profile (name / language / assistant name) lives in Room.
        ProfileEntity updated = new ProfileEntity();
        updated.userName = textOf(binding.inputUserName.getText());
        updated.assistantName = textOf(binding.inputAssistantName.getText());
        if (updated.assistantName.isEmpty()) {
            updated.assistantName = "Jarvis";
        }
        int checked = binding.groupLanguage.getCheckedRadioButtonId();
        if (checked == R.id.radio_english) {
            updated.language = SettingsStore.LANG_ENGLISH;
        } else if (checked == R.id.radio_bangla) {
            updated.language = SettingsStore.LANG_BANGLA;
        } else {
            updated.language = SettingsStore.LANG_MIXED;
        }
        updated.createdAt = profile.get().createdAt != 0
                ? profile.get().createdAt : System.currentTimeMillis();
        profile.save(updated, null);

        // Apply voice changes immediately, without restarting the app.
        ServiceLocator.get().tts().refresh();
    }

    // --------------------------------------------------------------- helpers

    private static String textOf(CharSequence cs) {
        return cs == null ? "" : cs.toString().trim();
    }

    private static String emptyToDefault(String value, String fallback) {
        return value == null || value.isEmpty() ? fallback : value;
    }

    /**
     * Decimal sizes, so a 546,660,344-byte file reads as the "547 MB" the
     * model is advertised as.
     */
    private static String humanBytes(long bytes) {
        if (bytes <= 0) {
            return "0 MB";
        }
        if (bytes >= 1_000_000_000L) {
            return String.format(Locale.US, "%.2f GB", bytes / 1_000_000_000.0);
        }
        if (bytes >= 1_000_000L) {
            return String.format(Locale.US, "%.0f MB", bytes / 1_000_000.0);
        }
        return String.format(Locale.US, "%.0f kB", bytes / 1000.0);
    }
}
