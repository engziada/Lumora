package com.firestick.aura.launcher.manager;

import android.app.ActivityManager;
import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.os.Process;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** On-demand local reports. No polling, persisted app history or network requests. */
public final class AppUsage {
    private AppUsage() {}

    public static boolean allowed(Context context) {
        AppOpsManager ops = context.getSystemService(AppOpsManager.class);
        return ops != null && ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(), context.getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    public static final class Entry {
        public final int uid;
        public String name, pkg;
        public long rx, tx, last;
        public boolean visible;

        Entry(int uid) { this.uid = uid; }
        public long total() { return rx + tx; }
    }

    public static final class Report {
        public final List<Entry> rows = new ArrayList<>();
        public boolean wifi, ethernet;
        public long total;
    }

    static void add(Map<Integer, Entry> entries, int uid, long rx, long tx) {
        if (rx <= 0 && tx <= 0) return;
        Entry row = entries.computeIfAbsent(uid, Entry::new);
        row.rx += Math.max(0, rx);
        row.tx += Math.max(0, tx);
    }

    private static boolean network(NetworkStatsManager manager, int type, long start, long end,
                                   Map<Integer, Entry> rows) {
        Map<Integer, Entry> values = new HashMap<>();
        try (NetworkStats data = manager.querySummary(type, null, start, end)) {
            if (data == null) return false;
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (data.hasNextBucket() && data.getNextBucket(bucket)) {
                add(values, bucket.getUid(), bucket.getRxBytes(), bucket.getTxBytes());
            }
        } catch (Exception unsupported) {
            return false;
        }
        for (Entry row : values.values()) add(rows, row.uid, row.rx, row.tx);
        return true;
    }

    static void rank(Report report, Map<Integer, Entry> entries) {
        report.rows.addAll(entries.values());
        for (Entry row : report.rows) report.total += row.total();
        report.rows.sort((a, b) -> Long.compare(b.total(), a.total()));
    }

    public static Report usage(Context context) {
        Report report = new Report();
        if (!allowed(context)) return report;
        NetworkStatsManager manager = context.getSystemService(NetworkStatsManager.class);
        if (manager == null) return report;
        long end = System.currentTimeMillis(), start = end - TimeUnit.DAYS.toMillis(30);
        Map<Integer, Entry> entries = new HashMap<>();
        report.wifi = network(manager, ConnectivityManager.TYPE_WIFI, start, end, entries);
        report.ethernet = network(manager, ConnectivityManager.TYPE_ETHERNET, start, end, entries);
        rank(report, entries);
        PackageManager pm = context.getPackageManager();
        for (Entry row : report.rows) {
            row.name = row.uid == -4 ? "Removed apps" : row.uid == -5 ? "Tethering" : "UID " + row.uid;
            try {
                String[] packages = pm.getPackagesForUid(row.uid);
                if (packages == null || packages.length == 0) continue;
                if (packages.length > 1) {
                    row.name = "Shared UID " + row.uid + " · " + packages.length + " packages";
                } else {
                    row.pkg = packages[0];
                    row.name = pm.getApplicationLabel(pm.getApplicationInfo(row.pkg, 0)).toString();
                }
            } catch (Exception hidden) { /* Retain the UID if Fire OS restricts the label. */ }
        }
        return report;
    }

    public static List<Entry> background(Context context) {
        PackageManager pm = context.getPackageManager();
        ActivityManager manager = context.getSystemService(ActivityManager.class);
        Set<String> running = new HashSet<>();
        try {
            List<ActivityManager.RunningAppProcessInfo> processes = manager.getRunningAppProcesses();
            if (processes != null) for (ActivityManager.RunningAppProcessInfo p : processes) {
                if (p.pkgList != null && p.importance > ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND)
                    java.util.Collections.addAll(running, p.pkgList);
            }
        } catch (RuntimeException ignored) {}
        Map<String, Long> recent = new HashMap<>();
        if (allowed(context)) {
            long now = System.currentTimeMillis(), since = now - TimeUnit.DAYS.toMillis(1);
            try {
                UsageStatsManager history = context.getSystemService(UsageStatsManager.class);
                for (UsageStats app : history.queryAndAggregateUsageStats(since, now).values()) {
                    if (app.getLastTimeUsed() >= since) recent.put(app.getPackageName(), app.getLastTimeUsed());
                }
            } catch (RuntimeException ignored) {}
        }
        Set<String> packages = new HashSet<>(recent.keySet());
        packages.addAll(running);
        List<Entry> result = new ArrayList<>();
        for (String pkg : packages) {
            if (context.getPackageName().equals(pkg)) continue;
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                if ((info.flags & ApplicationInfo.FLAG_STOPPED) != 0 || !info.enabled) continue;
                if (pm.getLeanbackLaunchIntentForPackage(pkg) == null && pm.getLaunchIntentForPackage(pkg) == null)
                    continue;
                Entry entry = new Entry(info.uid);
                entry.name = pm.getApplicationLabel(info).toString();
                entry.pkg = pkg;
                entry.visible = running.contains(pkg);
                entry.last = recent.getOrDefault(pkg, 0L);
                result.add(entry);
            } catch (Exception ignored) {}
        }
        result.sort((a, b) -> a.visible == b.visible ? Long.compare(b.last, a.last)
                : Boolean.compare(b.visible, a.visible));
        return result;
    }
}
