package com.jarvis.assistant.ui.access;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.R;
import com.jarvis.assistant.command.handlers.NotificationReadHandler;
import com.jarvis.assistant.databinding.ActivityAccessBinding;
import com.jarvis.assistant.databinding.ItemPermissionBinding;
import com.jarvis.assistant.service.JarvisAccessibilityService;

import java.util.ArrayList;
import java.util.List;

/**
 * One honest screen that shows every permission Jarvis can ask for, whether
 * it is currently granted, and a button that opens exactly the right place —
 * the system dialog for normal permissions, the dedicated settings page for
 * the two "special access" ones (notification listener and accessibility).
 *
 * <p>Nothing here is requested on startup: the owner decides, and every
 * request can also happen naturally while chatting.
 */
public class AccessActivity extends AppCompatActivity {

    /** One row in the list. */
    private static final class Row {
        final ItemPermissionBinding binding;
        final String runtimePermission;   // null = special-access row
        final String specialKey;          // "notif" / "a11y", or null

        Row(ItemPermissionBinding binding, String runtimePermission, String specialKey) {
            this.binding = binding;
            this.runtimePermission = runtimePermission;
            this.specialKey = specialKey;
        }
    }

    private ActivityAccessBinding binding;
    private final List<Row> rows = new ArrayList<>();

    private final ActivityResultLauncher<String> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(),
                    granted -> refresh());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAccessBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        buildRows();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Returning from a settings page must re-evaluate everything.
        refresh();
    }

    // ------------------------------------------------------------- building

    private void buildRows() {
        addSpecialRow("notif", R.string.access_notifications_title);
        addSpecialRow("a11y", R.string.access_accessibility_title);

        if (Build.VERSION.SDK_INT >= 33) {
            addRuntimeRow(Manifest.permission.POST_NOTIFICATIONS,
                    R.string.access_post_notifications);
        }
        addRuntimeRow(Manifest.permission.RECORD_AUDIO, R.string.access_mic);
        addRuntimeRow(Manifest.permission.READ_CONTACTS, R.string.access_contacts);
        addRuntimeRow(Manifest.permission.CALL_PHONE, R.string.access_call);
        addRuntimeRow(Manifest.permission.SEND_SMS, R.string.access_sms);
        addRuntimeRow(Manifest.permission.READ_CALENDAR, R.string.access_calendar);
    }

    private void addRuntimeRow(String permission, int titleRes) {
        ItemPermissionBinding row = ItemPermissionBinding.inflate(
                getLayoutInflater(), binding.containerRows, false);
        row.txtPermissionTitle.setText(titleRes);
        binding.containerRows.addView(row.getRoot());
        rows.add(new Row(row, permission, null));
    }

    private void addSpecialRow(String key, int titleRes) {
        ItemPermissionBinding row = ItemPermissionBinding.inflate(
                getLayoutInflater(), binding.containerRows, false);
        row.txtPermissionTitle.setText(titleRes);
        binding.containerRows.addView(row.getRoot());
        rows.add(new Row(row, null, key));
    }

    // ------------------------------------------------------------- refresh

    private void refresh() {
        for (Row row : rows) {
            if (row.runtimePermission != null) {
                boolean granted = ContextCompat.checkSelfPermission(this,
                        row.runtimePermission) == PackageManager.PERMISSION_GRANTED;
                row.binding.txtPermissionStatus.setText(
                        granted ? R.string.access_on : R.string.access_off);
                row.binding.btnPermission.setText(granted
                        ? R.string.access_granted : R.string.access_allow);
                row.binding.btnPermission.setEnabled(!granted);
                row.binding.btnPermission.setOnClickListener(v ->
                        permissionLauncher.launch(row.runtimePermission));
            } else if ("notif".equals(row.specialKey)) {
                boolean on = NotificationReadHandler.isEnabled(this);
                row.binding.txtPermissionStatus.setText(
                        on ? R.string.access_on : R.string.access_notifications_off);
                row.binding.btnPermission.setText(on
                        ? R.string.access_granted : R.string.access_allow);
                row.binding.btnPermission.setOnClickListener(v -> {
                    try {
                        startActivity(new Intent(
                                Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                    } catch (Exception ignored) {
                        // Some OEMs hide the page; fall back to app details.
                        openAppSettings();
                    }
                });
            } else {
                boolean on = JarvisAccessibilityService.isRunning();
                row.binding.txtPermissionStatus.setText(
                        on ? R.string.access_on : R.string.access_accessibility_off);
                row.binding.btnPermission.setText(on
                        ? R.string.access_granted : R.string.access_allow);
                row.binding.btnPermission.setOnClickListener(v -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    } catch (Exception ignored) {
                        openAppSettings();
                    }
                });
            }
        }
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (Exception ignored) {
            // Nothing more we can do; the status text still tells the truth.
        }
    }
}
