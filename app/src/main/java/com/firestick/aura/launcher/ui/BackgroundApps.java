package com.firestick.aura.launcher.ui;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.manager.AppUsage;
import com.firestick.aura.launcher.manager.PreferenceManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

public final class BackgroundApps {
    private BackgroundApps() {}

    public static void show(Activity activity, PreferenceManager prefs, Executor worker) {
        Runnable open = () -> worker.execute(() -> {
            List<AppUsage.Entry> apps = AppUsage.background(activity.getApplicationContext());
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed() || activity.isFinishing()) return;
                List<GlassMenu.Item> rows = new ArrayList<>();
                for (AppUsage.Entry app : apps) {
                    String status = activity.getString(app.visible ? R.string.bg_running : R.string.bg_recent);
                    rows.add(new GlassMenu.Item(R.drawable.ic_qa_recent, status + "  ·  " + app.name));
                }
                rows.add(new GlassMenu.Item(R.drawable.ic_qa_memory, activity.getString(R.string.manage_apps)));
                GlassMenu.show(activity, activity.getString(R.string.bg_apps),
                        activity.getString(apps.isEmpty() ? R.string.bg_none : R.string.bg_explain),
                        null, rows, false, (index, item) ->
                                details(activity, index < apps.size() ? apps.get(index).pkg : null));
            });
        });
        if (prefs.isSettingsLocked() || !prefs.getLockedApps().isEmpty()) {
            LockPad.verify(activity, prefs, activity.getString(R.string.bg_apps), open::run);
        } else open.run();
    }

    public static void details(Activity activity, String pkg) {
        try {
            Intent intent = pkg == null ? new Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)
                    : new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null));
            activity.startActivity(intent);
        } catch (RuntimeException unavailable) {
            if (pkg != null) details(activity, null);
            else Toast.makeText(activity, R.string.settings_open_failed, Toast.LENGTH_LONG).show();
        }
    }
}
