package com.firestick.aura.launcher.manager;

import android.content.Context;
import android.os.PowerManager;
import java.net.HttpURLConnection;
import java.util.HashSet;
import java.util.Set;

/** Automatic artwork and catalogue requests only. Manual playback has its own lifecycle. */
public final class AutoTraffic {
    public static final int PREVIEW_MS = 15_000;
    public static final int GUIDE_PREVIEW_MS = 120_000;

    public static long guideRemaining(long firstStart, long now) {
        return Math.max(0L, GUIDE_PREVIEW_MS - Math.max(0L, now - firstStart));
    }
    private static PowerManager power;
    private static PreferenceManager prefs;
    private static final Set<HttpURLConnection> active = new HashSet<>();

    private AutoTraffic() {}

    public static void init(Context context) {
        power = context.getSystemService(PowerManager.class);
        prefs = new PreferenceManager(context);
    }

    public static boolean allowGuidePreview(boolean optedIn, boolean optionalTraffic, boolean focused,
                                            boolean reducedMotion, boolean locked) {
        return optedIn && optionalTraffic && focused && !reducedMotion && !locked;
    }

    public static boolean awake() { return power == null || power.isInteractive(); }
    public static boolean optional() { return awake() && (prefs == null || !prefs.dataSaver()); }

    static synchronized boolean begin(HttpURLConnection request) {
        if (!awake()) return false;
        active.add(request);
        return true;
    }

    static synchronized void end(HttpURLConnection request) { active.remove(request); }

    public static void cancel() {
        HttpURLConnection[] requests;
        synchronized (AutoTraffic.class) {
            requests = active.toArray(new HttpURLConnection[0]);
            active.clear();
        }
        for (HttpURLConnection request : requests) request.disconnect();
    }
}
