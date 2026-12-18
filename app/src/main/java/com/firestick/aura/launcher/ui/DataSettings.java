package com.firestick.aura.launcher.ui;

import android.app.Activity;
import android.app.Dialog;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.net.ConnectivityManager;
import android.os.Process;
import android.text.format.Formatter;
import android.widget.TextView;
import android.widget.Toast;
import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.manager.PreferenceManager;
import java.util.*;
import java.util.concurrent.Executor;

/** Self-UID only. No usage access permission, polling service or external analytics. */
public final class DataSettings {
    private DataSettings() {}

    public static void show(Activity activity, PreferenceManager prefs, Executor io) {
        List<GlassMenu.Item> rows = Arrays.asList(
                new GlassMenu.Item(R.drawable.ic_web, activity.getString(R.string.data_saver)).checked(prefs.dataSaver()),
                new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.data_guide)).checked(prefs.guideAutoplay()),
                new GlassMenu.Item(R.drawable.ic_act_info, activity.getString(R.string.data_bitrate, prefs.previewKbps())));
        Dialog[] dataMenu = new Dialog[1];
        Dialog menu = GlassMenu.show(activity, activity.getString(R.string.data_title),
                activity.getString(R.string.data_reading), null, rows, true, (index, item) -> {
            if (index == 0) prefs.setDataSaver(item.isChecked());
            else if (index == 1) prefs.setGuideAutoplay(item.isChecked());
            else {
                quality(activity, prefs, (TextView) ((android.view.ViewGroup) dataMenu[0].findViewById(R.id.menuItems))
                        .getChildAt(index).findViewById(R.id.rowLabel));
                return;
            }
            if (prefs.dataSaver()) Toast.makeText(activity, R.string.data_paused, Toast.LENGTH_SHORT).show();
        });
        dataMenu[0] = menu;
        TextView totals = menu.findViewById(R.id.menuSubtitle);
        totals.setTextSize(12);
        totals.setMaxLines(5);
        totals.setTextColor(androidx.core.content.ContextCompat.getColor(activity, R.color.nova_text));
        TextView hint = new TextView(activity);
        hint.setText(R.string.data_saver_hint);
        hint.setTextSize(12);
        hint.setTextColor(totals.getCurrentTextColor());
        hint.setPadding(0, (int) (8 * activity.getResources().getDisplayMetrics().density), 0, 0);
        ((android.view.ViewGroup) menu.findViewById(R.id.menuItems)).addView(hint);
        io.execute(() -> {
            String result;
            try {
                Calendar day = Calendar.getInstance();
                long now = day.getTimeInMillis();
                day.set(Calendar.HOUR_OF_DAY, 0);
                day.set(Calendar.MINUTE, 0);
                day.set(Calendar.SECOND, 0);
                day.set(Calendar.MILLISECOND, 0);
                String today = usage(activity, R.string.data_today, day.getTimeInMillis(), now);
                day.set(Calendar.DAY_OF_MONTH, 1);
                result = today + "\n" + usage(activity, R.string.data_month, day.getTimeInMillis(), now)
                        + "\n" + activity.getString(R.string.data_delay);
            } catch (Exception unsupported) {
                result = activity.getString(R.string.data_unavailable);
            }
            String text = result;
            activity.runOnUiThread(() -> { if (menu.isShowing()) totals.setText(text); });
        });
    }

    private static String usage(Activity activity, int label, long from, long now) throws Exception {
        NetworkStatsManager manager = activity.getSystemService(NetworkStatsManager.class);
        long down = 0, up = 0;
        try (NetworkStats stats = manager.queryDetailsForUid(ConnectivityManager.TYPE_WIFI, null,
                from, now, Process.myUid())) {
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (stats.hasNextBucket() && stats.getNextBucket(bucket)) {
                down += bucket.getRxBytes();
                up += bucket.getTxBytes();
            }
        }
        return activity.getString(R.string.data_totals, activity.getString(label),
                Formatter.formatShortFileSize(activity, down), Formatter.formatShortFileSize(activity, up));
    }

    private static void quality(Activity activity, PreferenceManager prefs, TextView label) {
        int[] rates = {350, 750, 1500};
        List<GlassMenu.Item> choices = new ArrayList<>();
        for (int rate : rates) choices.add(new GlassMenu.Item(R.drawable.ic_tv,
                activity.getString(R.string.data_rate, rate)).checked(rate == prefs.previewKbps()));
        GlassMenu.show(activity, activity.getString(R.string.data_limit), activity.getString(R.string.data_limit_hint),
                null, choices, false, (index, item) -> {
                    prefs.setPreviewKbps(rates[index]);
                    label.setText(activity.getString(R.string.data_bitrate, rates[index]));
                });
    }
}
