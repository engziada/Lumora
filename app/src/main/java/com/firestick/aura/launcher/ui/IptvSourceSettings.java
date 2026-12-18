package com.firestick.aura.launcher.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.appcompat.app.AppCompatActivity;
import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.manager.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;

public final class IptvSourceSettings {
    private static final int PLUTO = 0, SAMSUNG = 1, REGION = 2, FREE_TV = 3, ADD = 4, CATALOG = 5, PLUTO_ONLY = 6, FIRST_PLAYLIST = 7;
    private IptvSourceSettings() { }
    public static void show(AppCompatActivity activity, ExecutorService io) {
        adultListsOpen = false;
        SharedPreferences prefs = activity.getSharedPreferences("iptv_sources", Context.MODE_PRIVATE);
        List<IptvSources.Source> sources = IptvSources.read(prefs);
        List<GlassMenu.Item> items = new ArrayList<>();
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_pluto_source))
                .checked(prefs.getBoolean(FastGuide.PLUTO, true)));
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_samsung_source))
                .checked(prefs.getBoolean(FastGuide.SAMSUNG, false)));
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_fast_region,
                regionName(activity, prefs.getString(IptvRepository.FAST_REGION, FastGuide.AUTO)))));
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_curated_source))
                .checked(prefs.getBoolean("free_tv", true)));
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_source_add)));
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_catalog)));
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.pluto_only))
                .checked(prefs.getBoolean(IptvRepository.PLUTO_ONLY, true)));
        for (IptvSources.Source source : sources)
            items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_source_remove, source.name)));
        // Toggles keep the menu open; the other rows close it and reopen it when its labels change.
        Dialog[] menu = new Dialog[1];
        menu[0] = GlassMenu.show(activity, activity.getString(R.string.iptv_sources), null, null, items, true, (index, item) -> {
            if (index == PLUTO) prefs.edit().putBoolean(FastGuide.PLUTO, item.isChecked()).apply();
            else if (index == SAMSUNG) prefs.edit().putBoolean(FastGuide.SAMSUNG, item.isChecked()).apply();
            else if (index == FREE_TV) prefs.edit().putBoolean("free_tv", item.isChecked()).apply();
            else if (index == REGION) pickRegion(activity, prefs, () -> { menu[0].dismiss(); show(activity, io); });
            else if (index == PLUTO_ONLY) prefs.edit().putBoolean(IptvRepository.PLUTO_ONLY, item.isChecked()).apply();
            else if (index == CATALOG) pickLists(activity, prefs, io);
            else if (index >= FIRST_PLAYLIST) {
                sources.remove(index - FIRST_PLAYLIST);
                IptvSources.save(prefs, sources);
                menu[0].dismiss();
                show(activity, io);
            } else {
                menu[0].dismiss();
                if (sources.size() >= 5) info(activity, R.string.iptv_source_limit);
                else addPlaylist(activity, io, prefs);
            }
        });
    }

    /** Whether the 18+ lists are open for this visit to the settings screen. */
    private static boolean adultListsOpen;

    /**
     * The known lists, under two headings: free ones, and 18+ ones behind the lock key. A row adds
     * its list by downloading and counting it, and its tick removes it again.
     */
    private static void pickLists(AppCompatActivity activity, SharedPreferences prefs, ExecutorService io) {
        List<PlaylistCatalog.Entry> catalog = PlaylistCatalog.load(activity);
        Set<String> picks = PlaylistCatalog.picks(prefs);
        List<GlassMenu.Item> items = new ArrayList<>();
        List<PlaylistCatalog.Entry> rows = new ArrayList<>();
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_catalog_free)));
        rows.add(null);
        for (PlaylistCatalog.Entry entry : catalog) if (!entry.adult) addListRow(activity, prefs, picks, entry, items, rows);
        items.add(new GlassMenu.Item(R.drawable.ic_tv, activity.getString(R.string.iptv_catalog_adult)));
        rows.add(null);
        if (adultListsOpen) for (PlaylistCatalog.Entry entry : catalog) if (entry.adult) addListRow(activity, prefs, picks, entry, items, rows);
        Dialog[] menu = new Dialog[1];
        menu[0] = GlassMenu.show(activity, activity.getString(R.string.iptv_catalog), activity.getString(R.string.iptv_catalog_hint),
                null, items, true, (index, item) -> {
                    PlaylistCatalog.Entry entry = rows.get(index);
                    if (entry == null) {
                        if (adultListsOpen) return;
                        menu[0].dismiss();
                        LockPad.verify(activity, new PreferenceManager(activity),
                                activity.getString(R.string.iptv_adults_unlock), () -> {
                                    adultListsOpen = true;
                                    pickLists(activity, prefs, io);
                                });
                        return;
                    }
                    if (!item.isChecked()) {
                        PlaylistCatalog.pick(prefs, entry.id, false);
                        return;
                    }
                    menu[0].dismiss();
                    addList(activity, prefs, io, entry);
                });
    }

    private static void addListRow(AppCompatActivity activity, SharedPreferences prefs, Set<String> picks,
                                   PlaylistCatalog.Entry entry, List<GlassMenu.Item> items, List<PlaylistCatalog.Entry> rows) {
        String label = "ALL".equals(entry.region) ? entry.name : activity.getString(R.string.iptv_catalog_entry,
                entry.name, new Locale("", entry.region).getDisplayCountry());
        int[] measured = PlaylistCatalog.counts(prefs, entry.id);
        int count = measured == null ? entry.count() : measured[0];
        if (count > 0) label = activity.getString(R.string.iptv_catalog_count, label, count);
        items.add(new GlassMenu.Item(R.drawable.ic_tv, label).checked(picks.contains(entry.id)));
        rows.add(entry);
    }

    /** Downloads the list before switching it on, so a dead catalog entry cannot be added hopefully. */
    private static void addList(AppCompatActivity activity, SharedPreferences prefs, ExecutorService io,
                                PlaylistCatalog.Entry entry) {
        Dialog loading = Glass.info(activity, activity.getString(R.string.iptv_catalog),
                activity.getString(R.string.iptv_source_checking), null, null, null);
        io.execute(() -> {
            byte[] bytes = Http.getBounded(entry.url, 8000, 15000, 16 * 1024 * 1024);
            List<com.firestick.aura.launcher.model.IptvChannel> channels = bytes == null ? null
                    : IptvRepository.parsePlaylist(entry.clean(new String(bytes, StandardCharsets.UTF_8)), entry.region);
            int total = channels == null ? 0 : channels.size();
            if (total > 0) IptvRepository.cacheList(activity, "catalog-" + entry.id + ".m3u", bytes);
            int adultRows = 0;
            if (channels != null) for (com.firestick.aura.launcher.model.IptvChannel channel : channels)
                if (entry.adult || channel.isAdult()) adultRows++;
            final int measured = total, measuredAdult = adultRows;
            activity.runOnUiThread(() -> {
                if (activity.isDestroyed()) return;
                loading.dismiss();
                if (measured == 0) { info(activity, R.string.iptv_source_invalid); return; }
                PlaylistCatalog.pick(prefs, entry.id, true);
                PlaylistCatalog.setCounts(prefs, entry.id, measured, measuredAdult);
                android.widget.Toast.makeText(activity, activity.getString(R.string.iptv_catalog_added,
                        entry.adult ? measuredAdult : measured), android.widget.Toast.LENGTH_SHORT).show();
                pickLists(activity, prefs, io);
            });
        });
    }

    private static void pickRegion(AppCompatActivity activity, SharedPreferences prefs, Runnable changed) {
        String current = prefs.getString(IptvRepository.FAST_REGION, FastGuide.AUTO);
        List<String> codes = new ArrayList<>(Arrays.asList(FastGuide.REGIONS));
        codes.sort(Comparator.comparing(code -> regionName(activity, code)));
        codes.add(0, FastGuide.AUTO);
        List<GlassMenu.Item> items = new ArrayList<>();
        for (String code : codes)
            items.add(new GlassMenu.Item(R.drawable.ic_tv, regionName(activity, code)).checked(code.equals(current)));
        GlassMenu.show(activity, activity.getString(R.string.iptv_fast_region_title),
                activity.getString(R.string.iptv_fast_region_hint), null, items, false, (index, item) -> {
                    prefs.edit().putString(IptvRepository.FAST_REGION, codes.get(index)).apply();
                    changed.run();
                });
    }

    private static String regionName(Context context, String code) {
        return FastGuide.AUTO.equals(code) ? context.getString(R.string.iptv_fast_region_auto)
                : new Locale("", code.toUpperCase(Locale.ROOT)).getDisplayCountry();
    }

    private static void addPlaylist(AppCompatActivity activity, ExecutorService io, SharedPreferences prefs) {
        TextPrompt.show(activity, activity.getString(R.string.iptv_source_name), null, "", false, name ->
            TextPrompt.show(activity, activity.getString(R.string.iptv_source_url),
                    activity.getString(R.string.iptv_source_hint), "", true, url -> {
                if (!IptvSources.validUrl(url)) { info(activity, R.string.iptv_source_invalid); return; }
                Dialog loading = Glass.info(activity, activity.getString(R.string.iptv_sources),
                        activity.getString(R.string.iptv_source_checking), null, null, null);
                io.execute(() -> {
                    byte[] bytes = Http.getBounded(url, 8000, 15000, 8 * 1024 * 1024);
                    List<com.firestick.aura.launcher.model.IptvChannel> rows = bytes == null ? null
                            : IptvRepository.parsePlaylist(new String(bytes, StandardCharsets.UTF_8), "ALL");
                    if (rows != null && !rows.isEmpty())
                        IptvRepository.cacheList(activity, "custom-" + Http.sha1(url) + ".m3u", bytes);
                    activity.runOnUiThread(() -> {
                        if (activity.isDestroyed()) return;
                        loading.dismiss();
                        if (rows == null || rows.isEmpty()) { info(activity, R.string.iptv_source_invalid); return; }
                        List<IptvSources.Source> latest = IptvSources.read(prefs);
                        for (IptvSources.Source existing : latest) if (existing.url.equals(url)) {
                            info(activity, R.string.iptv_source_duplicate); return;
                        }
                        if (latest.size() >= 5) { info(activity, R.string.iptv_source_limit); return; }
                        latest.add(new IptvSources.Source(name.substring(0, Math.min(40, name.length())), url));
                        IptvSources.save(prefs, latest);
                        info(activity, R.string.iptv_source_saved);
                    });
                });
            }));
    }

    private static void info(AppCompatActivity activity, int message) {
        Glass.info(activity, activity.getString(R.string.iptv_sources), activity.getString(message), null, null, null);
    }
}
