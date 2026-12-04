package com.firestick.aura.launcher.ui;

import android.app.Dialog;
import android.content.Context;
import androidx.appcompat.app.AppCompatActivity;
import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.manager.AppLock;
import com.firestick.aura.launcher.manager.MovieSources;
import com.firestick.aura.launcher.manager.PreferenceManager;

import java.util.ArrayList;
import java.util.List;

/** Settings for the sources behind the 18+ films shelf. Opens only after the lock key when one is set. */
public final class MovieSourceSettings {
    private static final int EPORNER = 0, ARCHIVE = 1, SERVER = 2, SERVER_CLEAR = 3, PORNDB = 4;

    private MovieSourceSettings() { }

    public static void open(AppCompatActivity activity, PreferenceManager preferences) {
        if (AppLock.hasCode(preferences)) {
            LockPad.verify(activity, preferences, activity.getString(R.string.lock_sub_manage), () -> show(activity));
        } else {
            show(activity);
        }
    }

    private static void show(AppCompatActivity activity) {
        MovieSources sources = new MovieSources(activity);
        List<GlassMenu.Item> items = new ArrayList<>();
        items.add(new GlassMenu.Item(R.drawable.ic_nav_movies, activity.getString(R.string.movie_src_eporner))
                .checked(sources.eporner()));
        items.add(new GlassMenu.Item(R.drawable.ic_nav_movies, activity.getString(R.string.movie_src_archive))
                .checked(sources.archiveDeep()));
        items.add(new GlassMenu.Item(R.drawable.ic_nav_movies, sources.serverReady()
                ? activity.getString(R.string.movie_src_server_set, sources.serverType(), sources.serverUrl())
                : activity.getString(R.string.movie_src_server)));
        items.add(new GlassMenu.Item(R.drawable.ic_nav_movies, activity.getString(R.string.movie_src_server_clear)));
        items.add(new GlassMenu.Item(R.drawable.ic_nav_movies, activity.getString(sources.pornDbKey().isEmpty()
                ? R.string.movie_src_porndb : R.string.movie_src_porndb_set)));
        Dialog[] menu = new Dialog[1];
        menu[0] = GlassMenu.show(activity, activity.getString(R.string.movie_src_title),
                activity.getString(R.string.movie_src_hint), null, items, true, (index, item) -> {
            if (index == EPORNER) sources.setEporner(item.isChecked());
            else if (index == ARCHIVE) sources.setArchiveDeep(item.isChecked());
            else if (index == SERVER) { menu[0].dismiss(); pickServer(activity, sources); }
            else if (index == SERVER_CLEAR) { sources.clearServer(); menu[0].dismiss(); show(activity); }
            else if (index == PORNDB) { menu[0].dismiss(); askPornDb(activity, sources); }
        });
    }

    private static void pickServer(AppCompatActivity activity, MovieSources sources) {
        List<GlassMenu.Item> types = new ArrayList<>();
        types.add(new GlassMenu.Item(R.drawable.ic_nav_movies, "Jellyfin"));
        types.add(new GlassMenu.Item(R.drawable.ic_nav_movies, "Stash"));
        GlassMenu.show(activity, activity.getString(R.string.movie_src_server), null, null, types, false, (index, item) -> {
            String type = index == 0 ? MovieSources.JELLYFIN : MovieSources.STASH;
            TextPrompt.show(activity, activity.getString(R.string.movie_src_server_url),
                    activity.getString(R.string.movie_src_server_url_hint), sources.serverUrl(), false, url -> {
                String base = MovieSources.cleanBase(url);
                if (!MovieSources.validServer(base)) { info(activity, R.string.movie_src_server_bad); return; }
                TextPrompt.show(activity, activity.getString(R.string.movie_src_server_key),
                        activity.getString(R.string.movie_src_server_key_hint), "", true, key -> {
                    sources.setServer(type, base, key);
                    info(activity, R.string.movie_src_server_saved);
                });
            });
        });
    }

    private static void askPornDb(AppCompatActivity activity, MovieSources sources) {
        TextPrompt.show(activity, activity.getString(R.string.movie_src_porndb),
                activity.getString(R.string.movie_src_porndb_hint), "", true, key -> {
            sources.setPornDbKey(key);
            info(activity, R.string.movie_src_porndb_saved);
        });
    }

    private static void info(Context activity, int message) {
        if (activity instanceof AppCompatActivity) {
            Glass.info((AppCompatActivity) activity, activity.getString(R.string.movie_src_title),
                    activity.getString(message), null, null, null);
        }
    }
}
