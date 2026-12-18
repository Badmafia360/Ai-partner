package com.jarvis.assistant.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.util.Log;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.jarvis.assistant.JarvisApp;
import com.jarvis.assistant.util.StartupLog;

/**
 * Last-resort screen: instead of flashing and closing, the app opens and
 * shows the actual crash so it can be reported (screenshot) or read from
 * {@code Download/jarvis-startup-log.txt}.
 *
 * <p>Built programmatically on purpose — if XML inflation is what crashed,
 * an XML-backed screen would crash too.
 */
public final class CrashScreen {

    /** Only the newest part of the breadcrumb log is shown. */
    private static final int MAX_LOG_CHARS = 4000;

    private CrashScreen() {
    }

    /** Replaces the activity's content view with a readable crash report. */
    public static void show(Activity activity, Throwable error) {
        try {
            int pad = dp(activity, 20);

            LinearLayout column = new LinearLayout(activity);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(pad, pad, pad, pad);

            TextView heading = new TextView(activity);
            heading.setText("Jarvis couldn't start");
            heading.setTextSize(20f);
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            heading.setPadding(0, 0, 0, dp(activity, 8));
            column.addView(heading);

            Throwable startupFailure = JarvisApp.startupFailure;
            if (startupFailure != null && startupFailure != error) {
                column.addView(label(activity, "Failed during Application.onCreate:"));
                column.addView(trace(activity, Log.getStackTraceString(startupFailure)));
            }

            column.addView(label(activity, "Failed while opening the screen:"));
            column.addView(trace(activity, Log.getStackTraceString(error)));

            column.addView(label(activity, "Startup steps so far:"));
            column.addView(trace(activity, tail(StartupLog.contents())));

            column.addView(label(activity, "What to do:"));
            column.addView(body(activity,
                    "Take a screenshot of this screen and send it to me — it has "
                            + "everything needed to fix it. The same report is saved as "
                            + "Download/jarvis-startup-log.txt (if the file manager can "
                            + "see it)."));

            ScrollView scroll = new ScrollView(activity);
            scroll.setFillViewport(true);
            scroll.addView(column);
            activity.setContentView(scroll);
        } catch (Throwable ignored) {
            // Nothing left to try — let the original crash propagate.
            Log.e("CrashScreen", "could not render crash report", ignored);
        }
    }

    private static TextView label(Activity activity, String text) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(13f);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setPadding(0, dp(activity, 14), 0, dp(activity, 4));
        return view;
    }

    private static TextView trace(Activity activity, CharSequence text) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTypeface(Typeface.MONOSPACE);
        view.setTextSize(10.5f);
        view.setTextIsSelectable(true);
        return view;
    }

    private static TextView body(Activity activity, String text) {
        TextView view = new TextView(activity);
        view.setText(text);
        view.setTextSize(12.5f);
        view.setLineSpacing(0f, 1.25f);
        return view;
    }

    private static int dp(Activity activity, int value) {
        float density = activity.getResources().getDisplayMetrics().density;
        return Math.round(value * density);
    }

    /** Shortens the breadcrumb log so the screen stays readable. */
    private static String tail(String log) {
        if (log == null || log.length() <= MAX_LOG_CHARS) {
            return log == null ? "" : log;
        }
        return "…" + log.substring(log.length() - MAX_LOG_CHARS);
    }
}
