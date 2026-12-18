package com.jarvis.assistant.util;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.ContactsContract;

import androidx.annotation.Nullable;

/**
 * Resolves a first-name-ish string to a real contact.
 *
 * <p>Only ever queried when the owner has granted {@code READ_CONTACTS} —
 * the handlers check that first and ask for it with a friendly explanation.
 */
public final class ContactsLookup {

    /** A matched contact. */
    public static final class Contact {
        public final String displayName;
        public final String phone;

        public Contact(String displayName, String phone) {
            this.displayName = displayName;
            this.phone = phone;
        }
    }

    private ContactsLookup() {
    }

    /**
     * @param namePart e.g. "mom", "rafi", "amaa" — matched case-insensitively
     *                 against the contact's display name
     * @return the best match, or {@code null}
     */
    @Nullable
    public static Contact find(Context context, String namePart) {
        if (namePart == null || namePart.trim().isEmpty()) {
            return null;
        }
        String needle = sanitize(namePart);
        if (needle.isEmpty()) {
            return null;
        }

        String[] projection = {
                ContactsContract.Contacts.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
        };
        String selection = ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
                + " LIKE ?";
        String[] args = {"%" + needle + "%"};

        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    projection, selection, args,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            if (cursor == null || !cursor.moveToFirst()) {
                return null;
            }
            int nameIndex = cursor.getColumnIndex(
                    ContactsContract.Contacts.DISPLAY_NAME);
            int numberIndex = cursor.getColumnIndex(
                    ContactsContract.CommonDataKinds.Phone.NUMBER);

            String name = nameIndex >= 0 ? cursor.getString(nameIndex) : null;
            String number = numberIndex >= 0 ? cursor.getString(numberIndex) : null;

            if (number == null || number.trim().isEmpty()) {
                return null;
            }
            return new Contact(name == null ? namePart : name, number.trim());
        } catch (Exception e) {
            return null;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    /** Digits only, so "01711 22-33" becomes diallable/WhatsApp-able. */
    public static String digitsOnly(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** URI for a tel: intent. */
    public static Uri telUri(String number) {
        return Uri.parse("tel:" + digitsOnly(number));
    }

    private static String sanitize(String s) {
        String trimmed = s.trim();
        // Strip common trailing verbs so "call mom please" still matches "mom".
        for (String junk : new String[]{" please", " kore", " কর", " কো"} ) {
            if (trimmed.endsWith(junk)) {
                trimmed = trimmed.substring(0, trimmed.length() - junk.length());
            }
        }
        return trimmed.trim();
    }
}
