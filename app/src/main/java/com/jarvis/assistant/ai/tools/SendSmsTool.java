package com.jarvis.assistant.ai.tools;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.telephony.SmsManager;

import androidx.core.content.ContextCompat;

import com.google.gson.JsonObject;
import com.jarvis.assistant.ai.ToolRegistry;
import com.jarvis.assistant.di.ServiceLocator;
import com.jarvis.assistant.util.ContactsLookup;

/**
 * {@code send_sms} — sends a text message to a contact.
 *
 * <p>Straight to the carrier (no WhatsApp/Telegram integration), so it needs
 * {@code SEND_SMS}. If it isn't granted the model is told to ask the owner to
 * say the request out loud, which triggers the permission dialog.
 */
public class SendSmsTool implements ToolRegistry.LocalTool {

    @Override
    public String name() {
        return "send_sms";
    }

    @Override
    public String description() {
        return "Send an SMS text message to a contact by name. Use only when "
                + "the owner explicitly asks to text/message someone.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject name = new JsonObject();
        name.addProperty("type", "string");
        name.addProperty("description", "The contact's name as they said it.");

        JsonObject message = new JsonObject();
        message.addProperty("type", "string");
        message.addProperty("description", "The message body to send.");

        JsonObject properties = new JsonObject();
        properties.add("name", name);
        properties.add("message", message);

        JsonObject schema = new JsonObject();
        schema.addProperty("type", "object");
        schema.add("properties", properties);

        com.google.gson.JsonArray required = new com.google.gson.JsonArray();
        required.add("name");
        required.add("message");
        schema.add("required", required);
        return schema;
    }

    @Override
    public String execute(JsonObject args) {
        String wanted = read(args, "name");
        String body = read(args, "message");
        if (wanted.isEmpty() || body.isEmpty()) {
            return fail("name and message are required", false);
        }

        Context context = ServiceLocator.applicationContext();
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return fail("Permission READ_CONTACTS is not granted. Ask the user to "
                    + "repeat the request so the permission dialog appears.", true);
        }

        ContactsLookup.Contact contact = ContactsLookup.find(context, wanted);
        if (contact == null) {
            return fail("No contact matches \"" + wanted + "\"", false);
        }

        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
                != PackageManager.PERMISSION_GRANTED) {
            return fail("Permission SEND_SMS is not granted. Ask the user to "
                    + "repeat the request so the permission dialog appears.", true);
        }

        try {
            SmsManager.getDefault().sendTextMessage(contact.phone, null, body,
                    null, null);
        } catch (Exception e) {
            return fail("Could not send the message on this device", false);
        }

        JsonObject ok = new JsonObject();
        ok.addProperty("ok", true);
        ok.addProperty("sent_to", contact.displayName);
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
}
