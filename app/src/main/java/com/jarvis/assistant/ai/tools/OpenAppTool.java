package com.jarvis.assistant.ai.tools;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.google.gson.JsonObject;
import com.jarvis.assistant.ai.ToolRegistry;
import com.jarvis.assistant.di.ServiceLocator;

import java.util.List;
import java.util.Locale;

/**
 * {@code open_app} — launches another installed app by its display name.
 *
 * <p>Only the launcher intent is queried, so the app never needs
 * {@code QUERY_ALL_PACKAGES} (which app stores reject on submission).
 */
public class OpenAppTool implements ToolRegistry.LocalTool {

    @Override
    public String name() {
        return "open_app";
    }

    @Override
    public String description() {
        return "Open another app installed on the phone (YouTube, Chrome, "
                + "WhatsApp…) by name. Use when the owner asks you to open, "
                + "launch or start an app.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject app = new JsonObject();
        app.addProperty("type", "string");
        app.addProperty("description", "The app's display name, e.g. \"YouTube\".");

        JsonObject properties = new JsonObject();
        properties.add("name", app);

        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);

        com.google.gson.JsonArray required = new com.google.gson.JsonArray();
        required.add("name");
        schema.add("required", required);
        return schema;
    }

    @Override
    public String execute(JsonObject args) {
        String wanted = read(args, "name");
        if (wanted.isEmpty()) {
            return fail("name is required");
        }
        String needle = wanted.toLowerCase(Locale.ROOT);

        Context context = ServiceLocator.applicationContext();
        PackageManager pm = context.getPackageManager();

        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(launcher,
                PackageManager.MATCH_DEFAULT_ONLY);

        String packageName = null;
        String label = null;
        if (apps != null) {
            for (ResolveInfo info : apps) {
                String appLabel = String.valueOf(info.loadLabel(pm));
                String pkg = info.activityInfo != null
                        ? info.activityInfo.packageName : "";
                if (appLabel.toLowerCase(Locale.ROOT).contains(needle)
                        || pkg.toLowerCase(Locale.ROOT).contains(needle)) {
                    packageName = pkg;
                    label = appLabel;
                    break;
                }
            }
        }

        if (packageName == null) {
            return fail("No installed app matches \"" + wanted + "\"");
        }

        Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return fail("Could not open " + label);
        }

        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        ok.addProperty("opened", label);
        return ok.toString();
    }

    private static String fail(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", message);
        return o.toString();
    }

    private static String read(JsonObject args, String key) {
        if (args == null || !args.has(key) || args.get(key).isJsonNull()) {
            return "";
        }
        try {
            return args.get(key).getAsString().trim();
        } catch (Exception e) {
            return "";
        }
    }
}
