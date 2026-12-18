package com.jarvis.assistant.command.handlers;

import android.content.Context;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraManager;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.jarvis.assistant.command.CommandHandler;
import com.jarvis.assistant.command.CommandResult;
import com.jarvis.assistant.util.TextMatcher;

/**
 * Turns the camera torch (flashlight) on/off. Works fully offline.
 *
 * <p>Wording handled: "torch on", "flashlight off", "টর্চ জ্বালাও",
 * "flash করো", "turn off the flashlight", …
 */
public class TorchHandler implements CommandHandler {

    private static final String[] TRIGGER = {
            "torch", "flashlight", "flash light", "ফ্ল্যাশ", "টর্চ", "ল্যাম্প"
    };

    private static final String[] OFF = {
            "off", "stop", "close", "disable", "band", "বন্ধ", "নিভাও", "নিভাই"
    };

    /**
     * Last state we set in this process. There is no public API for reading
     * the current torch state back, so we remember our own.
     */
    private static boolean torchOn;

    @Override
    @Nullable
    public CommandResult handle(Context context, String rawText, String normalized) {
        if (!TextMatcher.containsAny(normalized, TRIGGER)) {
            return null;
        }

        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            return CommandResult.needing(android.Manifest.permission.CAMERA,
                    "I need the camera permission to use the flashlight. "
                            + "It only controls the LED — no photos are taken.");
        }

        CameraManager manager =
                (CameraManager) context.getSystemService(Context.CAMERA_SERVICE);
        if (manager == null) {
            return CommandResult.of("I couldn't reach the camera service on this phone.");
        }

        try {
            String cameraId = findBackCamera(manager);
            if (cameraId == null) {
                return CommandResult.of("This phone doesn't seem to have a flashlight.");
            }

            boolean turnOn = !TextMatcher.containsAny(normalized, OFF);
            // "toggle"/"switch" flips the last state we set.
            if (TextMatcher.containsAny(normalized, new String[]{"toggle", "switch"})) {
                turnOn = !torchOn;
            }
            manager.setTorchMode(cameraId, turnOn);
            torchOn = turnOn;
            return CommandResult.of(turnOn ? "Flashlight on." : "Flashlight off.");
        } catch (CameraAccessException e) {
            torchOn = false;
            return CommandResult.of("I couldn't control the flashlight on this device.");
        } catch (RuntimeException e) {
            torchOn = false;
            return CommandResult.of("Something is using the camera right now — "
                    + "I couldn't switch the flashlight.");
        }
    }

    private static String findBackCamera(CameraManager manager) throws CameraAccessException {
        for (String id : manager.getCameraIdList()) {
            Integer facing = manager.getCameraCharacteristics(id).get(
                    android.hardware.camera2.CameraCharacteristics.LENS_FACING);
            if (facing != null
                    && facing == android.hardware.camera2.CameraCharacteristics.LENS_FACING_BACK) {
                return id;
            }
        }
        String[] ids = manager.getCameraIdList();
        return ids.length > 0 ? ids[0] : null;
    }
}
