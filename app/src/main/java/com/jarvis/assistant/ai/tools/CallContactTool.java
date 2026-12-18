package com.jarvis.assistant.ai.tools;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import androidx.core.content.ContextCompat;

import com.google.gson.JsonObject;
import com.jarvis.assistant.ai.ToolRegistry;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.util.ContactsLookup;

/**
 * {@code call_contact} — places a call to someone in the owner's contacts.
 *
 * <p>Both dangerous permissions are checked here. When one is missing the
 * tool reports it to the model instead of throwing, so the model can ask the
 * owner to grant it (saying "call mom" out loud then triggers the friendly
 * permission dialog).
 */
public class CallContactTool implements ToolRegistry.LocalTool {

    @Override
    public String name() {
        return "call_contact";
    }

    @Override
    public String description() {
        return "Place a phone call to a contact by name (\"mom\", \"Rafi\"). "
                + "Use only when the owner explicitly asks to call someone.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject name = new JsonObject();
        name.addProperty("type", "string");
        name.addProperty("description", "The contact's name as they said it.");

        JsonObject properties = new JsonObject();
        properties.add("name", name);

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
            return fail("name is required", false);
        }

        Context context = ServiceLocator.applicationContext();
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return fail("Permission READ_CONTACTS is not granted. Ask the user to "
                    + "say \"call \" followed by the name so the permission "
                    + "dialog appears.", true);
        }

        ContactsLookup.Contact contact = ContactsLookup.find(context, wanted);
        if (contact == null) {
            return fail("No contact matches \"" + wanted + "\"", false);
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CALL_PHONE)
                != PackageManager.PERMISSION_GRANTED) {
            return fail("Permission CALL_PHONE is not granted. Ask the user to "
                    + "repeat the request so the permission dialog appears.", true);
        }

        Intent intent = new Intent(Intent.ACTION_CALL,
                ContactsLookup.telUri(contact.phone))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            return fail("Could not dial " + contact.displayName, false);
        }

        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        ok.addProperty("calling", contact.displayName);
        ok.addProperty("number", contact.phone);
        return ok.toString();
    }

    private static String fail(String message, boolean permission) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", message);
        o.addProperty("permission_required", permission);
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

    /** Kept for symmetry with the SMS tool's tel: URI usage. */
    static Uri telUri(String number) {
        return ContactsLookup.telUri(number);
    }
}
