package com.jarvis.assistant.service;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.Nullable;

import com.jarvis.assistant.automation.AppTaskRunner;

/**
 * Lets Jarvis drive the phone's UI by voice when the owner enables it in the
 * Permissions screen (Android requires an explicit opt-in in Settings →
 * Accessibility).
 *
 * <p>Two jobs:
 *
 * <ol>
 *   <li><b>Global actions</b> — back, home, recent apps, screen on/off and
 *       scrolling. These need no window access at all.</li>
 *   <li><b>App automation</b> — "open Messenger and type…". To place text in
 *       a field and press Send, the service must read the target app's view
 *       tree, which is what {@code canRetrieveWindowContent} is enabled for.</li>
 * </ol>
 *
 * <p>The privacy line is held by <i>when</i>, not by capability: events are
 * handed to {@link AppTaskRunner} only while a single, explicitly spoken task
 * is in flight, and every node helper refuses to run without one. Outside a
 * task the event is dropped unread, exactly as before — Jarvis acts on
 * command, it does not passively watch the screen.
 */
public class JarvisAccessibilityService extends AccessibilityService {

    /**
     * Cap on nodes visited per search. Real message screens can expose
     * thousands of nodes; a bounded walk keeps a mis-timed search from
     * stalling the main thread on which accessibility events arrive.
     */
    private static final int MAX_NODES = 400;

    /** How deep into the tree to look before giving up. */
    private static final int MAX_DEPTH = 40;

    /** How far up from a matched node to look for a clickable ancestor. */
    private static final int MAX_CLIMB = 6;

    /** How many of these services are alive (0 or 1 in practice). */
    private static volatile JarvisAccessibilityService instance;

    public static boolean isRunning() {
        return instance != null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
    }

    @Override
    public void onDestroy() {
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || !AppTaskRunner.get().isActive()) {
            // Nothing asked for the screen: drop it unread. This is the
            // "acts on command, never observes" guarantee.
            return;
        }
        CharSequence pkg = event.getPackageName();
        AppTaskRunner.get().onScreenChanged(
                event.getEventType(),
                pkg == null ? null : pkg.toString());
    }

    @Override
    public void onInterrupt() {
    }

    // ------------------------------------------------------- window access

    /** The active window's root node, or {@code null} when unavailable. */
    @Nullable
    public static AccessibilityNodeInfo root() {
        JarvisAccessibilityService service = instance;
        if (service == null) {
            return null;
        }
        try {
            return service.getRootInActiveWindow();
        } catch (Exception e) {
            // A window can disappear between the call and the binder reply.
            return null;
        }
    }

    /** True when {@code packageName} is the app currently on screen. */
    public static boolean isForeground(String packageName) {
        if (packageName == null) {
            return false;
        }
        AccessibilityNodeInfo node = root();
        if (node == null) {
            return false;
        }
        CharSequence shown = node.getPackageName();
        return shown != null && packageName.contentEquals(shown);
    }

    // -------------------------------------------------------------- typing

    /**
     * Replaces the text of the focused input, or of the first editable field
     * on screen when nothing has focus yet.
     *
     * @return {@code false} when no editable field exists yet — the runner
     *         retries, because the field is often still animating in
     */
    public static boolean setText(String text) {
        AccessibilityNodeInfo target = findEditable();
        if (target == null) {
            return false;
        }
        Bundle args = new Bundle();
        args.putCharSequence(
                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                text == null ? "" : text);
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }

    /**
     * True when a text field is already available — used by
     * {@link com.jarvis.assistant.automation.Step#reveal} to skip a tap it
     * no longer needs to perform.
     */
    public static boolean hasEditableField() {
        return findEditable() != null;
    }

    @Nullable
    private static AccessibilityNodeInfo findEditable() {
        AccessibilityNodeInfo node = root();
        if (node == null) {
            return null;
        }
        try {
            AccessibilityNodeInfo focused =
                    node.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focused != null && focused.isEditable()) {
                return focused;
            }
        } catch (Exception ignored) {
            // Fall through to the tree walk.
        }
        return firstMatch(node, new Matcher() {
            @Override
            public boolean matches(AccessibilityNodeInfo n) {
                return n.isEditable();
            }
        });
    }

    // ------------------------------------------------------------- tapping

    /**
     * Clicks the first control whose text, content description or view id
     * matches any of {@code labels} (a {@code |}-separated list, from
     * {@link com.jarvis.assistant.automation.Step#tap}).
     *
     * <p>Matching is tried in decreasing confidence — exact label, then view
     * id, then a label <i>containing</i> the word — because "Send" appears in
     * far too many unrelated places to accept a loose match first.
     *
     * @return {@code false} when nothing matched; the caller decides whether
     *         that is fatal
     */
    public static boolean tapLabel(String pipeSeparatedLabels) {
        if (pipeSeparatedLabels == null || pipeSeparatedLabels.isEmpty()) {
            return false;
        }
        String[] labels = pipeSeparatedLabels.split("\\|");
        for (String l : labels) {
            String trimmed = l.trim();
            if (!trimmed.isEmpty() && tapOne(trimmed)) {
                return true;
            }
        }
        return false;
    }

    /** Tries one label against every node, strongest match first. */
    private static boolean tapOne(String label) {
        final String wanted = label.toLowerCase(java.util.Locale.ROOT);
        AccessibilityNodeInfo root = root();
        if (root == null) {
            return false;
        }

        // Pass 1 — exact text or content description.
        AccessibilityNodeInfo hit = firstMatch(root, new Matcher() {
            @Override
            public boolean matches(AccessibilityNodeInfo n) {
                return equalsLabel(n, wanted);
            }
        });
        if (hit != null) {
            return click(hit);
        }

        // Pass 2 — the resource id, e.g. "com.whatsapp:id/send".
        hit = firstMatch(root, new Matcher() {
            @Override
            public boolean matches(AccessibilityNodeInfo n) {
                String id = n.getViewIdResourceName();
                if (id == null) {
                    return false;
                }
                String tail = id.substring(id.lastIndexOf(':') + 1)
                        .toLowerCase(java.util.Locale.ROOT);
                return tail.equals(wanted) || tail.contains(wanted.replace(' ', '_'));
            }
        });
        if (hit != null) {
            return click(hit);
        }

        // Pass 3 — loose containment. Last, because "send" also appears
        // inside "Send to chat list", "Report send failure", and so on.
        hit = firstMatch(root, new Matcher() {
            @Override
            public boolean matches(AccessibilityNodeInfo n) {
                return looseLabel(n, wanted);
            }
        });
        return hit != null && click(hit);
    }

    private static boolean equalsLabel(AccessibilityNodeInfo n, String wanted) {
        CharSequence text = n.getText();
        if (text != null
                && wanted.equals(text.toString().trim()
                .toLowerCase(java.util.Locale.ROOT))) {
            return true;
        }
        CharSequence desc = n.getContentDescription();
        return desc != null && wanted.equals(
                desc.toString().trim().toLowerCase(java.util.Locale.ROOT));
    }

    private static boolean looseLabel(AccessibilityNodeInfo n, String wanted) {
        CharSequence text = n.getText();
        if (text != null && containsWord(
                text.toString().toLowerCase(java.util.Locale.ROOT), wanted)) {
            return true;
        }
        CharSequence desc = n.getContentDescription();
        return desc != null && containsWord(
                desc.toString().toLowerCase(java.util.Locale.ROOT), wanted);
    }

    /** Whole-word containment, so "send" does not match "resend history". */
    private static boolean containsWord(String haystack, String word) {
        if (haystack == null || word == null || word.isEmpty()) {
            return false;
        }
        int at = haystack.indexOf(word);
        while (at >= 0) {
            boolean startOk = at == 0 || !Character.isLetterOrDigit(haystack.charAt(at - 1));
            int end = at + word.length();
            boolean endOk = end >= haystack.length()
                    || !Character.isLetterOrDigit(haystack.charAt(end));
            if (startOk && endOk) {
                return true;
            }
            at = haystack.indexOf(word, at + 1);
        }
        return false;
    }

    /**
     * Clicks the node itself if it is clickable, otherwise the nearest
     * clickable ancestor — send buttons are frequently a TextView inside a
     * LinearLayout, where only the parent accepts ACTION_CLICK.
     */
    private static boolean click(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cursor = node;
        for (int i = 0; cursor != null && i < MAX_CLIMB; i++) {
            if (cursor.isClickable()) {
                return cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            cursor = cursor.getParent();
        }
        // Nothing clickable anywhere up: try anyway rather than fail silently.
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    // ------------------------------------------------------------- search

    private interface Matcher {
        boolean matches(AccessibilityNodeInfo node);
    }

    /**
     * Depth-first search for the first node matching {@code matcher}.
     *
     * <p>Nodes are intentionally <b>not</b> recycled: {@code recycle()} is a
     * no-op from API 33, and releasing a parent that still has a live child
     * reference is the classic way to throw
     * {@code IllegalStateException} on older releases. The walk is bounded by
     * {@link #MAX_NODES} instead.
     */
    @Nullable
    private static AccessibilityNodeInfo firstMatch(AccessibilityNodeInfo root,
                                                     Matcher matcher) {
        if (root == null || matcher == null) {
            return null;
        }
        return walk(root, matcher, 0, new int[]{MAX_NODES});
    }

    @Nullable
    private static AccessibilityNodeInfo walk(AccessibilityNodeInfo node,
                                              Matcher matcher,
                                              int depth,
                                              int[] budget) {
        if (node == null || depth > MAX_DEPTH || budget[0]-- <= 0) {
            return null;
        }
        try {
            if (matcher.matches(node)) {
                return node;
            }
            int count = node.getChildCount();
            for (int i = 0; i < count; i++) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child == null) {
                    continue;
                }
                AccessibilityNodeInfo hit = walk(child, matcher, depth + 1, budget);
                if (hit != null) {
                    return hit;
                }
            }
        } catch (Exception swallowed) {
            // The tree changed under us (app redrew) — treat as "not found"
            // and let the caller retry on the next event.
        }
        return null;
    }

    // ------------------------------------------------------------ actions

    /** @return true when the service could perform the action */
    public static boolean performGlobal(String action) {
        JarvisAccessibilityService service = instance;
        if (service == null || action == null) {
            return false;
        }
        switch (action) {
            case "back":
                return service.performGlobalAction(GLOBAL_ACTION_BACK);
            case "home":
                return service.performGlobalAction(GLOBAL_ACTION_HOME);
            case "recents":
                return service.performGlobalAction(GLOBAL_ACTION_RECENTS);
            case "screen_off":
                // GLOBAL_ACTION_LOCK_SCREEN only exists from API 28.
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P) {
                    return false;
                }
                return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
            case "quick_settings":
                return service.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS);
            case "notifications":
                return service.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
            case "scroll_down":
                return service.scroll(false);
            case "scroll_up":
                return service.scroll(true);
            default:
                return false;
        }
    }

    /** Scrolls the current screen by injecting a swipe gesture. */
    private boolean scroll(boolean up) {
        android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
        int x = metrics.widthPixels / 2;
        int startY = up ? (int) (metrics.heightPixels * 0.75f)
                : (int) (metrics.heightPixels * 0.3f);
        int endY = up ? (int) (metrics.heightPixels * 0.3f)
                : (int) (metrics.heightPixels * 0.75f);

        android.graphics.Path path = new android.graphics.Path();
        path.moveTo(x, startY);
        path.lineTo(x, endY);

        android.accessibilityservice.GestureDescription.StrokeDescription stroke =
                new android.accessibilityservice.GestureDescription.StrokeDescription(
                        path, 0, 300);
        android.accessibilityservice.GestureDescription gesture =
                new android.accessibilityservice.GestureDescription.Builder()
                        .addStroke(stroke)
                        .build();
        return dispatchGesture(gesture, null, null);
    }

    /** Opens this app (used when a command needs the owner's attention). */
    public static void openAssistant() {
        JarvisAccessibilityService service = instance;
        if (service == null) {
            return;
        }
        Intent intent = new Intent(service, com.jarvis.assistant.ui.chat.MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        service.startActivity(intent);
    }
}
