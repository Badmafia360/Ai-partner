package com.jarvis.assistant.automation;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Turns a spoken app name ("messenger", "ইউটিউব") into a package + launch
 * intent.
 *
 * <p>Two passes, most reliable first:
 *
 * <ol>
 *   <li><b>Known aliases.</b> Matching only on the launcher label fails for
 *       the two apps people say most: the label "Messenger" belongs to
 *       {@code com.facebook.orca} but a phone may also have the plain
 *       "Messages" app, and "YouTube" lives in a package called
 *       {@code com.google.android.youtube} — neither is findable by guessing
 *       the label alone. Bangla spellings are listed here too because
 *       {@link com.jarvis.assistant.util.TextMatcher#normalize} only folds
 *       digits, not script.</li>
 *   <li><b>Launcher label / package substring</b>, for everything else.</li>
 * </ol>
 *
 * <p>Only MAIN/LAUNCHER activities are queried, so {@code QUERY_ALL_PACKAGES}
 * is never needed — the manifest declares the matching {@code <queries>} entry
 * instead. Without that entry Android returns a filtered list and most apps
 * look uninstalled, which is exactly the bug this class was written to avoid.
 */
public final class AppResolver {

    /** What a resolution attempt found. */
    public static final class Hit {
        public final String packageName;
        public final String label;

        Hit(String packageName, String label) {
            this.packageName = packageName;
            this.label = label;
        }
    }

    /** Alias (already normalised, lower-case) → package. Ordered, first wins. */
    private static final Map<String, String> ALIASES = new HashMap<>();

    static {
        // Messaging — the apps this feature exists for.
        ALIASES.put("messenger", "com.facebook.orca");
        ALIASES.put("fb messenger", "com.facebook.orca");
        ALIASES.put("facebook messenger", "com.facebook.orca");
        ALIASES.put("মেসেঞ্জার", "com.facebook.orca");
        ALIASES.put("মেসেঞ্জারে", "com.facebook.orca");

        ALIASES.put("whatsapp", "com.whatsapp");
        ALIASES.put("whats app", "com.whatsapp");
        ALIASES.put("ভ্হাটসঅ্যাপ", "com.whatsapp");
        ALIASES.put("হোয়াটসঅ্যাপ", "com.whatsapp");
        ALIASES.put("whatsapp business", "com.whatsapp.w4b");

        ALIASES.put("telegram", "org.telegram.messenger");
        ALIASES.put("টেলিগ্রাম", "org.telegram.messenger");
        ALIASES.put("imo", "com.imo.android.imoim");
        ALIASES.put("imo মেসেঞ্জার", "com.imo.android.imoim");

        // Social.
        ALIASES.put("facebook", "com.facebook.katana");
        ALIASES.put("ফেসবুক", "com.facebook.katana");
        ALIASES.put("instagram", "com.instagram.android");
        ALIASES.put("ইনস্টাগ্রাম", "com.instagram.android");
        ALIASES.put("twitter", "com.twitter.android");
        ALIASES.put("tiktok", "com.zhiliaoapp.musically");
        ALIASES.put("টিকটক", "com.zhiliaoapp.musically");
        ALIASES.put("snapchat", "com.snapchat.android");
        ALIASES.put("linkedin", "com.linkedin.android");

        // Everyday apps.
        ALIASES.put("youtube", "com.google.android.youtube");
        ALIASES.put("you tube", "com.google.android.youtube");
        ALIASES.put("ইউটিউব", "com.google.android.youtube");
        ALIASES.put("yt studio", "com.google.android.apps.youtube.creatorapp");
        ALIASES.put("chrome", "com.android.chrome");
        ALIASES.put("গুগল ক্রোম", "com.android.chrome");
        ALIASES.put("gmail", "com.google.android.gm");
        ALIASES.put("গুগল মেইল", "com.google.android.gm");
        ALIASES.put("maps", "com.google.android.apps.maps");
        ALIASES.put("গুগল ম্যাপ", "com.google.android.apps.maps");
        ALIASES.put("drive", "com.google.android.apps.docs.editors.docs");
        ALIASES.put("google drive", "com.google.android.apps.docs.editors.docs");
        ALIASES.put("photos", "com.google.android.apps.photos");
        ALIASES.put("spotify", "com.spotify.music");
        ALIASES.put("netflix", "com.netflix.mediaclient");
        ALIASES.put("zoom", "us.zoom.videomeetings");
        ALIASES.put("discord", "com.discord");
        ALIASES.put("slack", "com.Slack");
        ALIASES.put("paytm", "net.one97.paytm");
        ALIASES.put("bKash", "com.bKash.customer");
        ALIASES.put("bkash", "com.bKash.customer");
    }

    private AppResolver() {
    }

    /**
     * @return the best match for {@code name}, or {@code null} when no
     *         installed app matches
     */
    @Nullable
    public static Hit resolve(Context context, String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        String needle = normalize(name);
        if (needle.isEmpty()) {
            return null;
        }

        PackageManager pm = context.getPackageManager();

        // 1) Exact alias. Must still be installed — an alias that isn't
        //    present must fall through to the label scan, not win by default.
        String aliased = ALIASES.get(needle);
        if (aliased == null) {
            // "messenger খোলো" style leftovers: try the first word only.
            int space = needle.indexOf(' ');
            if (space > 0) {
                aliased = ALIASES.get(needle.substring(0, space));
            }
        }
        if (aliased != null && pm.getLaunchIntentForPackage(aliased) != null) {
            return new Hit(aliased, labelOf(pm, aliased));
        }

        // 2) Scan the launcher activities for a label or package match.
        Intent launcher = new Intent(Intent.ACTION_MAIN);
        launcher.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(launcher,
                PackageManager.MATCH_DEFAULT_ONLY);
        if (apps == null || apps.isEmpty()) {
            return null;
        }

        // Prefer an exact label match over a substring one, so "chrome" hits
        // Chrome rather than whichever app happens to contain the letters.
        String bestPkg = null;
        String bestLabel = null;
        boolean exact = false;

        for (ResolveInfo info : apps) {
            if (info.activityInfo == null) {
                continue;
            }
            String pkg = info.activityInfo.packageName;
            String label = String.valueOf(info.loadLabel(pm));
            String labelLower = label.toLowerCase(Locale.ROOT);

            if (labelLower.equals(needle) || pkg.equals(needle)) {
                return new Hit(pkg, label);
            }
            if (!exact && (labelLower.contains(needle)
                    || pkg.toLowerCase(Locale.ROOT).contains(needle))) {
                bestPkg = pkg;
                bestLabel = label;
                exact = labelLower.equals(needle);
            }
        }
        return bestPkg == null ? null : new Hit(bestPkg, bestLabel);
    }

    /** True when {@code packageName} can be launched at all. */
    public static boolean isInstalled(Context context, String packageName) {
        return context.getPackageManager().getLaunchIntentForPackage(packageName)
                != null;
    }

    /**
     * Launch intent for a known package, or {@code null} when it isn't there.
     */
    @Nullable
    public static Intent launcherIntent(Context context, String packageName) {
        Intent intent = context.getPackageManager()
                .getLaunchIntentForPackage(packageName);
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return intent;
    }

    /** Display name of a package, or the package itself when unknown. */
    public static String labelOf(PackageManager pm, String packageName) {
        try {
            return String.valueOf(
                    pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)));
        } catch (Exception e) {
            return packageName;
        }
    }

    private static String normalize(String name) {
        // Reuse the command layer's normaliser: lower-case, Bengali digits
        // folded, whitespace collapsed.
        return com.jarvis.assistant.util.TextMatcher.normalize(name);
    }
}
