package com.firestick.aura.launcher.manager;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.firestick.aura.launcher.model.IptvChannel;
import com.firestick.aura.launcher.model.IptvCountry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads country metadata and on-demand country playlists from iptv-org. */
public final class IptvRepository {
    public interface CountriesCallback {
        void onLoaded(List<IptvCountry> countries, boolean failed);
    }

    public interface ChannelsCallback {
        void onLoaded(List<IptvChannel> channels, boolean failed);
    }

    private static final String API = "https://iptv-org.github.io/api";
    private static final String PLAYLISTS = "https://iptv-org.github.io/iptv/countries";
    private static final long CACHE_MAX_AGE_MS = 2L * 60L * 60L * 1000L;
    private static final Pattern ATTRIBUTE = Pattern.compile("(?:^|\\s)%s=\"([^\"]*)\"");
    /** Source preference: the FAST lineup region, {@link FastGuide#AUTO} or a region code. */
    public static final String FAST_REGION = "fast_region";

    private final android.content.SharedPreferences sources;
    private final List<PlaylistCatalog.Entry> catalog;
    private final File cacheDir;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ExecutorService downloads = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    // These catalogs are shared by every country selection. Keep their parsed forms for the
    // lifetime of the repository so RC navigation does not repeatedly parse tens of thousands
    // of JSON rows and the worldwide curated playlist.
    private List<IptvChannel> curatedChannels;
    private java.util.Map<String, List<ApiFeed>> apiFeeds;
    /** Channel IDs iptv-org blocks as NSFW. Its own playlists leave them out; other playlists may not. */
    private java.util.Set<String> nsfwIds;
    private long metadataLoaded;
    private final java.util.concurrent.atomic.AtomicInteger revision = new java.util.concurrent.atomic.AtomicInteger();
    private static final long LIST_MS = 12L * 60L * 60L * 1000L;
    private static final int LIST_BYTES = 16 * 1024 * 1024;

    /** Share a successfully validated playlist between Settings and the guide. */
    public static void cacheList(Context context, String name, byte[] bytes) {
        if (bytes == null || bytes.length > LIST_BYTES) return;
        Http.writeFile(new File(new File(context.getCacheDir(), "iptv"), name), bytes);
    }

    /** Explicit global selections remain available even when the base guide is regional. */
    static List<IptvChannel> selectedRows(List<IptvChannel> rows, String country, boolean restricted) {
        List<IptvChannel> result = new ArrayList<>();
        if (rows == null) return result;
        for (IptvChannel row : rows) {
            if (restricted || row.isAdult()) result.add(row.asAdult());
            else if ("ALL".equalsIgnoreCase(country) || "ALL".equalsIgnoreCase(row.country)
                    || country.equalsIgnoreCase(row.country)) result.add(row);
        }
        return result;
    }

    private static final class ListSource {
        final String url, file;
        final PlaylistCatalog.Entry entry;
        ListSource(String url, PlaylistCatalog.Entry entry) {
            this.url = url;
            this.entry = entry;
            file = entry == null ? "custom-" + Http.sha1(url) + ".m3u" : "catalog-" + entry.id + ".m3u";
        }
    }

    // Only public catalog IDs and counts. No private URLs, titles or credentials.
    private static volatile String report = "IPTV not loaded";
    public static String sourceReport() { return report; }

    public static final String PLUTO_ONLY = "adult_pluto_only";

    static List<IptvChannel> restrictedPolicy(List<IptvChannel> rows, boolean fromPluto, boolean plutoOnly) {
        if (!plutoOnly || fromPluto) return rows;
        List<IptvChannel> kept = new ArrayList<>(rows.size());
        for (IptvChannel row : rows) if (!row.isAdult()) kept.add(row);
        return kept;
    }

    public int missingRestricted() {
        if (sources.getBoolean(PLUTO_ONLY, true)) return 0;
        Set<String> ids = PlaylistCatalog.picks(sources);
        int missing = 0;
        for (PlaylistCatalog.Entry entry : catalog) if (entry.adult && !ids.contains(entry.id)) missing++;
        return missing;
    }

    /** Called only by the explicit action in the unlocked guide. */
    public void addRestricted() {
        Set<String> ids = PlaylistCatalog.picks(sources);
        for (PlaylistCatalog.Entry entry : catalog) if (entry.adult) ids.add(entry.id);
        sources.edit().putString(PlaylistCatalog.PICKS, String.join(",", ids)).apply();
    }

    private static void record(StringBuilder log, String id, List<IptvChannel> rows) {
        int restricted = 0;
        if (rows != null) for (IptvChannel row : rows) if (row.genres.contains("18+")) restricted++;
        log.append("\nIPTV ").append(id).append(" rows=").append(rows == null ? "failed" : rows.size())
                .append(" restricted=").append(restricted);
    }

    public void cancelLoads() { revision.incrementAndGet(); }


    private static final class ApiFeed {
        final String url;
        final String referrer;
        final String userAgent;
        ApiFeed(JSONObject row) {
            url = row.optString("url", "");
            referrer = row.optString("referrer", "");
            userAgent = row.optString("user_agent", "");
        }
    }

    public IptvRepository(Context context) {
        sources = context.getApplicationContext().getSharedPreferences("iptv_sources", Context.MODE_PRIVATE);
        catalog = PlaylistCatalog.load(context.getApplicationContext());
        cacheDir = new File(context.getApplicationContext().getCacheDir(), "iptv");
        //noinspection ResultOfMethodCallIgnored
        cacheDir.mkdirs();
    }

    public void loadCountries(CountriesCallback callback) {
        io.execute(() -> {
            String json = fetch(API + "/countries.json", "countries.json");
            List<IptvCountry> countries = parseCountries(json);
            boolean failed = countries == null;
            main.post(() -> callback.onLoaded(failed ? Collections.emptyList() : countries, failed));
        });
    }

    public void loadChannels(String countryCode, ChannelsCallback callback) {
        String code = countryCode == null ? "" : countryCode.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
        boolean worldwide = "ALL".equals(countryCode);
        if (!worldwide && code.length() != 2) {
            main.post(() -> callback.onLoaded(Collections.emptyList(), true));
            return;
        }
        int ticket = revision.incrementAndGet();
        io.execute(() -> {
            if (revision.get() != ticket) return;
            long now = System.currentTimeMillis();
            if (now - metadataLoaded >= CACHE_MAX_AGE_MS) {
                curatedChannels = null;
                apiFeeds = null;
                nsfwIds = null;
                metadataLoaded = now;
            }
            // Saved feed checks must be in memory before the guide filters this list.
            StreamAvailability.restore(cacheDir);
            java.util.concurrent.Future<String> primary = download(worldwide ? "https://iptv-org.github.io/iptv/index.m3u"
                    : PLAYLISTS + "/" + code + ".m3u", "country-" + code + ".m3u");
            String fastRegion = sources.getString(FAST_REGION, FastGuide.AUTO);
            java.util.concurrent.Future<List<IptvChannel>> pluto = sources.getBoolean(FastGuide.PLUTO, true)
                    ? fast(FastGuide.PLUTO, FastGuide.region(FastGuide.PLUTO, fastRegion, worldwide ? "" : code)) : null;
            java.util.concurrent.Future<List<IptvChannel>> samsung = sources.getBoolean(FastGuide.SAMSUNG, false)
                    ? fast(FastGuide.SAMSUNG, FastGuide.region(FastGuide.SAMSUNG, fastRegion, worldwide ? "" : code)) : null;
            boolean useCurated = sources.getBoolean("free_tv", true);
            java.util.concurrent.Future<String> curated = useCurated && curatedChannels == null ? download(
                    "https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8", "free-tv.m3u") : null;
            java.util.concurrent.Future<String> api = apiFeeds == null ? download(API + "/streams.json", "streams.json") : null;
            java.util.concurrent.Future<String> blocklist = nsfwIds == null ? download(API + "/blocklist.json", "blocklist.json") : null;
            java.util.Map<String, ListSource> selected = new java.util.LinkedHashMap<>();
            for (IptvSources.Source source : IptvSources.read(sources))
                selected.put(source.url, new ListSource(source.url, null));
            boolean plutoOnly = sources.getBoolean(PLUTO_ONLY, true);
            for (PlaylistCatalog.Entry entry : PlaylistCatalog.picked(catalog, sources)) {
                if (plutoOnly && entry.adult) selected.remove(entry.url);
                else selected.put(entry.url, new ListSource(entry.url, entry));
            }
            StringBuilder log = new StringBuilder("IPTV selected=" + selected.size()
                    + " missingRestricted=" + missingRestricted());
            String playlist = downloaded(primary);
            List<IptvChannel> channels = parsePlaylist(playlist, code.toUpperCase(Locale.ROOT));
            record(log, "country", channels);
            if (channels == null) channels = new ArrayList<>();
            if (useCurated && curatedChannels == null && curated != null) {
                curatedChannels = parseCurated(downloaded(curated));
            }
            if (useCurated) record(log, "free_tv", curatedChannels);
            if (useCurated && curatedChannels != null)
                channels = merge(channels, filterCountry(curatedChannels, countryCode));
            // Consume in bounded batches. Never hold every raw playlist or sort after each source.
            List<ListSource> plan = new ArrayList<>(selected.values());
            List<IptvChannel> additions = new ArrayList<>();
            for (int i = 0; i < plan.size(); i += 3) {
                if (revision.get() != ticket || Thread.currentThread().isInterrupted()) return;
                List<java.util.concurrent.Future<String>> batch = new ArrayList<>();
                for (int j = i; j < Math.min(plan.size(), i + 3); j++) {
                    ListSource list = plan.get(j);
                    batch.add(download(list.url, list.file));
                }
                for (int j = 0; j < batch.size(); j++) {
                    if (revision.get() != ticket) return;
                    PlaylistCatalog.Entry entry = plan.get(i + j).entry;
                    String raw = downloaded(batch.get(j));
                    String label = entry == null ? "custom_" + (i + j) : entry.id;
                    List<IptvChannel> rows = entry == null ? parsePlaylist(raw, "ALL")
                            : parsePlaylist(entry.clean(raw), entry.region);
                    List<IptvChannel> accepted = selectedRows(rows, countryCode, entry != null && entry.adult);
                    record(log, label + " parsed=" + (rows == null ? "failed" : rows.size()), accepted);
                    additions.addAll(accepted);
                }
            }
            if (revision.get() != ticket) return;
            if (!additions.isEmpty()) channels = merge(channels, additions);
            record(log, "merged", channels);
            if (apiFeeds == null) {
                String json = downloaded(api);
                if (json != null) apiFeeds = parseApiFeeds(json);
            }
            channels = addApiFeeds(channels, apiFeeds);
            if (nsfwIds == null) {
                String json = downloaded(blocklist);
                if (json != null) nsfwIds = parseNsfwIds(json);
            }
            channels = restrictedPolicy(markNsfw(channels, nsfwIds), false, plutoOnly);
            record(log, "classified", channels);
            List<IptvChannel> fastRows = new ArrayList<>();
            for (java.util.concurrent.Future<List<IptvChannel>> lineup : java.util.Arrays.asList(pluto, samsung)) {
                List<IptvChannel> rows = lineup == null ? null : downloaded(lineup);
                if (lineup != null) record(log, lineup == pluto ? "pluto" : "samsung", rows);
                if (rows != null) fastRows.addAll(restrictedPolicy(rows, lineup == pluto, plutoOnly));
            }
            channels = FastGuide.attach(channels, fastRows, worldwide ? "ALL" : code.toUpperCase(Locale.ROOT));
            if (revision.get() != ticket) return;
            record(log, "final", channels);
            report = log.toString();
            boolean failed = channels.isEmpty() && playlist == null;
            final List<IptvChannel> result = channels;
            main.post(() -> callback.onLoaded(failed ? Collections.emptyList() : result, failed));
        });
    }

    private java.util.concurrent.Future<String> download(String url, String cacheName) {
        return downloads.submit(() -> fetch(url, cacheName));
    }

    private java.util.concurrent.Future<List<IptvChannel>> fast(String service, String region) {
        return downloads.submit(() -> FastChannels.load(cacheDir, service, region));
    }

    private static <T> T downloaded(java.util.concurrent.Future<T> future) {
        try { return future.get(); }
        catch (InterruptedException stopped) { Thread.currentThread().interrupt(); return null; }
        catch (java.util.concurrent.ExecutionException unavailable) { return null; }
    }

    private String fetch(String url, String cacheName) {
        File file = new File(cacheDir, cacheName);
        boolean selected = cacheName.startsWith("custom-") || cacheName.startsWith("catalog-");
        if (file.isFile() && System.currentTimeMillis() - file.lastModified() < (selected ? LIST_MS : CACHE_MAX_AGE_MS)) {
            byte[] fresh = Http.readFile(file);
            if (fresh != null) return new String(fresh, StandardCharsets.UTF_8);
        }
        byte[] response = Http.getBounded(url, 8000, 15000, selected ? LIST_BYTES : 12 * 1024 * 1024);
        if (response != null && response.length > 0 && validDocument(response, cacheName)) {
            Http.writeFile(file, response);
            return new String(response, StandardCharsets.UTF_8);
        }
        byte[] stale = file.isFile() ? Http.readFile(file) : null;
        return stale == null ? null : new String(stale, StandardCharsets.UTF_8);
    }

    private static boolean validDocument(byte[] bytes, String name) {
        String text = new String(bytes, StandardCharsets.UTF_8).trim().replace("\uFEFF", "");
        if (!name.endsWith(".json")) return text.startsWith("#EXTM3U") || text.startsWith("#EXTINF:");
        try { new JSONArray(text); return true; }
        catch (Exception invalid) { return false; }
    }

    private static List<IptvCountry> parseCountries(String json) {
        if (json == null) return null;
        try {
            JSONArray rows = new JSONArray(json);
            List<IptvCountry> countries = new ArrayList<>(rows.length());
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String code = row.optString("code", "").trim().toUpperCase(Locale.ROOT);
                String name = row.optString("name", "").trim();
                String flag = row.optString("flag", "").trim();
                if (code.length() == 2 && !name.isEmpty()) {
                    countries.add(new IptvCountry(code, name, flag, Collections.emptyList()));
                }
            }
            countries.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
            return countries;
        } catch (Exception ignored) {
            return null;
        }
    }

    public static List<IptvChannel> parsePlaylist(String playlist, String countryCode) {
        if (playlist == null) return null;
        playlist = playlist.replace("\uFEFF", "");
        List<IptvChannel> channels = new ArrayList<>();
        java.util.Map<String, Integer> positions = new java.util.LinkedHashMap<>();
        Set<String> urls = new HashSet<>();
        String[] lines = playlist.split("\\r?\\n");
        String metadata = null;
        java.util.Map<String, String> requestHeaders = new java.util.HashMap<>();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF:")) {
                metadata = line;
                requestHeaders.clear();
                continue;
            }
            if (metadata != null && line.startsWith("#EXTVLCOPT:http-")) {
                int equals = line.indexOf('=');
                if (equals > 0) {
                    String key = line.substring(0, equals);
                    String value = line.substring(equals + 1).trim();
                    if ("#EXTVLCOPT:http-referrer".equals(key)) requestHeaders.put("Referer", value);
                    if ("#EXTVLCOPT:http-user-agent".equals(key)) requestHeaders.put("User-Agent", value);
                }
            }
            if (line.startsWith("#") || metadata == null) continue;

            int comma = metadataComma(metadata);
            String playlistName = comma >= 0 && comma + 1 < metadata.length()
                    ? metadata.substring(comma + 1).trim() : "";
            String name = attribute(metadata, "tvg-name");
            if (name.isEmpty()) name = playlistName;
            String originalId = attribute(metadata, "tvg-id");
            String id = originalId.split("@", 2)[0];
            // Shared placeholders cannot identify a station or serve as a favourite alias.
            switch (id.toLowerCase(Locale.ROOT)) {
                case "0": case "-1": case "null": case "undefined": case "n/a": case "unknown":
                    originalId = id = "";
                    break;
            }
            String country = attribute(metadata, "tvg-country").toUpperCase(Locale.ROOT);
            if (!country.matches("[A-Z]{2}")) country = id.matches(".*\\.[A-Za-z]{2}")
                    ? id.substring(id.length() - 2).toUpperCase(Locale.ROOT) : countryCode;
            if ("GB".equals(country)) country = "UK"; // iptv-org country selector uses UK.
            String logo = attribute(metadata, "tvg-logo");
            String group = attribute(metadata, "group-title");
            List<String> categories = new ArrayList<>();
            for (String category : group.split("[;|]")) {
                String normalized = category.trim();
                switch (normalized.toLowerCase(Locale.ROOT)) {
                    case "movie": case "movies": case "cinema": normalized = "Movies"; break;
                    case "music": normalized = "Music"; break;
                    // iptv-org's label for channels it has not categorised.
                    case "undefined": normalized = IptvChannel.OTHER; break;
                    default: if (IptvChannel.isAdultGroup(normalized)) normalized = "18+"; break;
                }
                if (!normalized.isEmpty() && !categories.contains(normalized)) categories.add(normalized);
            }
            if (!categories.contains("18+") && IptvChannel.isAdultName(name)) categories.add("18+");
            if (!name.isEmpty() && IptvSources.validUrl(line) && !IptvSources.isWebPage(line)) {
                String identity = id.isEmpty()
                        ? country + "|" + name.toLowerCase(Locale.ROOT) : id;
                if (urls.add(identity + "|" + line)) {
                    Integer position = positions.get(identity);
                    if (position == null) {
                        long stableId = Long.parseLong(Http.sha1(identity).substring(0, 15), 16);
                        positions.put(identity, channels.size());
                        channels.add(new IptvChannel(stableId, name, logo,
                                categories.isEmpty() ? "" : categories.get(0), categories,
                                country,
                                "", line, false, "", "", "", "", id,
                                Collections.singletonList(line), originalId.equals(id) ? Collections.emptyList()
                                        : Collections.singletonList(Long.parseLong(Http.sha1(originalId).substring(0, 15), 16)),
                                Collections.singletonMap(line, new java.util.HashMap<>(requestHeaders))));
                    } else {
                        IptvChannel first = channels.get(position);
                        List<String> feeds = new ArrayList<>(first.streamUrls);
                        if (feeds.size() < 30) feeds.add(line);
                        List<Long> legacy = new ArrayList<>(first.legacyIds);
                        legacy.add(Long.parseLong(Http.sha1(identity + "|" + line).substring(0, 15), 16));
                        if (!originalId.equals(id)) {
                            legacy.add(Long.parseLong(Http.sha1(originalId).substring(0, 15), 16));
                            legacy.add(Long.parseLong(Http.sha1(originalId + "|" + line).substring(0, 15), 16));
                        }
                        List<String> genres = new ArrayList<>(first.genres);
                        for (String genre : categories) if (!genres.contains(genre)) genres.add(genre);
                        java.util.Map<String, java.util.Map<String, String>> headers = new java.util.HashMap<>(first.streamHeaders);
                        if (feeds.contains(line)) headers.put(line, new java.util.HashMap<>(requestHeaders));
                        channels.set(position, new IptvChannel(first.id, first.name, first.logo,
                                first.category, genres, first.country, first.language, first.url, false,
                                "", "", "", "", first.channelId, feeds, legacy, headers));
                    }
                }
            }
            metadata = null;
        }
        channels.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
        return channels;
    }

    private static int metadataComma(String line) {
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == '"') quoted = !quoted;
            else if (line.charAt(i) == ',' && !quoted) return i;
        }
        return -1;
    }

    public static List<IptvChannel> parseCurated(String text) {
        // This provider uses country names as groups, rather than content categories.
        return parsePlaylist(text == null ? null : text.replaceAll("group-title=\"[^\"]*\"", "group-title=\"General\""), "ALL");
    }

    /** The channel IDs that iptv-org's blocklist.json gives the reason "nsfw". */
    public static java.util.Set<String> parseNsfwIds(String json) {
        java.util.Set<String> ids = new HashSet<>();
        try {
            JSONArray rows = new JSONArray(json);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row != null && "nsfw".equals(row.optString("reason"))) ids.add(row.optString("channel"));
            }
        } catch (Exception ignored) {
            // A broken download leaves the list empty; group and name matching still apply.
        }
        ids.remove("");
        return ids;
    }

    /** Files rows whose tvg-id is on the NSFW list under 18+ as well. */
    public static List<IptvChannel> markNsfw(List<IptvChannel> channels, java.util.Set<String> nsfwIds) {
        if (nsfwIds == null || nsfwIds.isEmpty()) return channels;
        List<IptvChannel> marked = new ArrayList<>(channels.size());
        for (IptvChannel channel : channels) marked.add(nsfwIds.contains(channel.channelId) ? channel.asAdult() : channel);
        return marked;
    }

    public static List<IptvChannel> filterCountry(List<IptvChannel> rows, String country) {
        List<IptvChannel> result = new ArrayList<>();
        for (IptvChannel row : rows) if ("ALL".equalsIgnoreCase(country) || country.equalsIgnoreCase(row.country)) result.add(row);
        return result;
    }

    /** Merge only unambiguous names; different canonical IDs must never be conflated. */
    public static List<IptvChannel> merge(List<IptvChannel> primary, List<IptvChannel> extra) {
        List<IptvChannel> result = new ArrayList<>(primary);
        java.util.Map<String, Integer> ids = new java.util.HashMap<>(), names = new java.util.HashMap<>(), urls = new java.util.HashMap<>();
        for (int i = 0; i < result.size(); i++) index(result.get(i), i, ids, names, urls);
        for (IptvChannel row : extra) {
            Integer at = row.channelId.isEmpty() ? null : ids.get(row.channelId.toLowerCase(Locale.ROOT));
            if (at == null) for (String url : row.streamUrls) { at = urls.get(url); if (at != null) break; }
            if (at == null && !row.name.trim().isEmpty()) at = names.get(nameKey(row));
            if (at != null && at >= 0) {
                IptvChannel old = result.get(at);
                if (!old.channelId.isEmpty() && !row.channelId.isEmpty() && !old.channelId.equalsIgnoreCase(row.channelId)) at = null;
            }
            if (at == null || at < 0) { at = result.size(); result.add(row); }
            else {
                IptvChannel old = result.get(at);
                List<String> feeds = new ArrayList<>(old.streamUrls), genres = new ArrayList<>(old.genres);
                List<Long> aliases = new ArrayList<>(old.legacyIds);
                for (String feed : row.streamUrls) if (!feeds.contains(feed) && feeds.size() < 30) feeds.add(feed);
                for (String genre : row.genres) if (!genres.contains(genre)) genres.add(genre);
                if (row.id != old.id && !aliases.contains(row.id)) aliases.add(row.id);
                for (Long alias : row.legacyIds) if (!aliases.contains(alias)) aliases.add(alias);
                java.util.Map<String, java.util.Map<String, String>> headers = new java.util.HashMap<>(row.streamHeaders);
                for (String feed : old.streamHeaders.keySet()) {
                    java.util.Map<String, String> combined = new java.util.HashMap<>(headers.getOrDefault(feed, Collections.emptyMap()));
                    combined.putAll(old.streamHeaders.get(feed));
                    headers.put(feed, combined);
                }
                result.set(at, new IptvChannel(old.id, old.name, old.logo.isEmpty() ? row.logo : old.logo,
                        old.category.isEmpty() ? row.category : old.category, genres, old.country, old.language,
                        old.url, old.isFavorite, "", "", "", "", old.channelId.isEmpty() ? row.channelId : old.channelId,
                        feeds, aliases, headers));
            }
            index(result.get(at), at, ids, names, urls);
        }
        result.sort((a,b) -> a.name.compareToIgnoreCase(b.name));
        return result;
    }

    private static String nameKey(IptvChannel channel) {
        return channel.country + "|" + channel.name.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private static void index(IptvChannel row, int at, java.util.Map<String,Integer> ids,
            java.util.Map<String,Integer> names, java.util.Map<String,Integer> urls) {
        if (!row.channelId.isEmpty()) ids.put(row.channelId.toLowerCase(Locale.ROOT), at);
        String key = nameKey(row);
        Integer previous = names.get(key);
        names.put(key, previous == null || previous == at ? at : -1);
        for (String url : row.streamUrls) urls.put(url, at);
    }

    public static List<IptvChannel> addApiFeeds(List<IptvChannel> channels, String json) {
        return addApiFeeds(channels, parseApiFeeds(json));
    }

    private static java.util.Map<String, List<ApiFeed>> parseApiFeeds(String json) {
        if (json == null) return Collections.emptyMap();
        java.util.Map<String, List<ApiFeed>> feeds = new java.util.HashMap<>();
        try {
            JSONArray rows = new JSONArray(json);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null || !IptvSources.validUrl(row.optString("url"))) continue;
                feeds.computeIfAbsent(row.optString("channel"), key -> new ArrayList<>()).add(new ApiFeed(row));
            }
        } catch (Exception invalid) { return Collections.emptyMap(); }
        return feeds;
    }

    private static List<IptvChannel> addApiFeeds(List<IptvChannel> channels,
            java.util.Map<String, List<ApiFeed>> feeds) {
        if (feeds == null || feeds.isEmpty()) return channels;
        List<IptvChannel> result = new ArrayList<>();
        for (IptvChannel channel : channels) {
            List<String> urls = new ArrayList<>(channel.streamUrls);
            java.util.Map<String, java.util.Map<String, String>> headers = new java.util.HashMap<>(channel.streamHeaders);
            for (ApiFeed row : feeds.getOrDefault(channel.channelId, Collections.emptyList())) {
                String url = row.url;
                if (!urls.contains(url) && urls.size() < 30) urls.add(url);
                if (!urls.contains(url)) continue;
                java.util.Map<String, String> entry = new java.util.HashMap<>();
                if (!row.referrer.isEmpty() && !row.referrer.contains("\r") && !row.referrer.contains("\n"))
                    entry.put("Referer", row.referrer);
                if (!row.userAgent.isEmpty() && !row.userAgent.contains("\r") && !row.userAgent.contains("\n"))
                    entry.put("User-Agent", row.userAgent);
                if (!entry.isEmpty()) headers.put(url, entry);
            }
            result.add(new IptvChannel(channel.id, channel.name, channel.logo, channel.category, channel.genres,
                    channel.country, channel.language, channel.url, channel.isFavorite, "", "", "", "",
                    channel.channelId, urls, channel.legacyIds, headers));
        }
        return result;
    }

    private static final java.util.Map<String, Pattern> ATTRIBUTES = new java.util.HashMap<>();
    static {
        for (String key : new String[]{"tvg-name", "tvg-id", "tvg-country", "tvg-logo", "group-title"}) {
            ATTRIBUTES.put(key, Pattern.compile(String.format(Locale.ROOT, ATTRIBUTE.pattern(), Pattern.quote(key)),
                    Pattern.CASE_INSENSITIVE));
        }
    }

    private static String attribute(String line, String name) {
        Matcher matcher = ATTRIBUTES.get(name).matcher(line);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    public void refreshChannels(String countryCode, ChannelsCallback callback) {
        io.execute(() -> {
            File[] files = cacheDir.listFiles();
            if (files != null) for (File cache : files) if (cache.isFile()) cache.setLastModified(0);
            curatedChannels = null;
            apiFeeds = null;
            nsfwIds = null;
            metadataLoaded = 0;
            FastChannels.clear();
        });
        // Reserve the revision immediately. The single IO queue runs invalidation first.
        loadChannels(countryCode, callback);
    }

    public void shutdown() {
        cancelLoads();
        io.shutdownNow();
        downloads.shutdownNow();
    }
}
