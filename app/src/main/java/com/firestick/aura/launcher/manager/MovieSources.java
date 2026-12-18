package com.firestick.aura.launcher.manager;

import android.content.Context;
import android.content.SharedPreferences;
import com.firestick.aura.launcher.model.Movie;
import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The extra sources behind the 18+ shelf: the Eporner API, deeper Internet Archive shelves,
 * a Jellyfin or Stash server the user runs, and ThePornDB descriptions. Pure Java apart from the
 * preferences, so JUnit covers every parser. The server key and the ThePornDB key live in the
 * secrets file that backups and device transfers exclude.
 */
public final class MovieSources {
    public static final String JELLYFIN = "jellyfin", STASH = "stash";
    static final String PREFS = "movie_sources", SECRETS = "lumora_secrets";
    private static final String EPORNER = "eporner", ARCHIVE_DEEP = "archive_deep", SERVER_TYPE = "server_type",
            SERVER_URL = "server_url", SERVER_KEY = "movie_server_key", PORNDB_KEY = "porndb_key";
    private static final String EPORNER_API = "https://www.eporner.com/api/v2/video/search/";
    private static final String PORNDB_API = "https://api.theporndb.net/scenes";

    private final SharedPreferences prefs, secrets;

    public MovieSources(Context context) {
        Context app = context.getApplicationContext();
        prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        secrets = app.getSharedPreferences(SECRETS, Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ settings

    public boolean eporner() { return prefs.getBoolean(EPORNER, true); }
    public void setEporner(boolean on) { prefs.edit().putBoolean(EPORNER, on).apply(); }
    public boolean archiveDeep() { return prefs.getBoolean(ARCHIVE_DEEP, true); }
    public void setArchiveDeep(boolean on) { prefs.edit().putBoolean(ARCHIVE_DEEP, on).apply(); }

    public String serverType() { return STASH.equals(prefs.getString(SERVER_TYPE, JELLYFIN)) ? STASH : JELLYFIN; }
    public String serverUrl() { return prefs.getString(SERVER_URL, ""); }
    public String serverKey() { return secrets.getString(SERVER_KEY, ""); }
    /** Resolve only items belonging to the currently selected personal library. */
    public String personalStream(Movie movie) {
        if (!serverReady() || !movie.source.equals(serverType())) return null;
        if (JELLYFIN.equals(movie.source) && movie.id.matches("[A-Za-z0-9]{8,64}"))
            return jellyfinStream(cleanBase(serverUrl()), movie.id, serverKey());
        if (STASH.equals(movie.source) && movie.id.matches("[0-9]{1,12}"))
            return stashStream(cleanBase(serverUrl()), movie.id, serverKey());
        return null;
    }

    public boolean serverReady() { return !serverUrl().isEmpty() && validServer(serverUrl()); }

    public void setServer(String type, String url, String key) {
        prefs.edit().putString(SERVER_TYPE, STASH.equals(type) ? STASH : JELLYFIN)
                .putString(SERVER_URL, cleanBase(url)).apply();
        secrets.edit().putString(SERVER_KEY, key == null ? "" : key.trim()).apply();
    }

    public void clearServer() {
        prefs.edit().remove(SERVER_URL).remove(SERVER_TYPE).apply();
        secrets.edit().remove(SERVER_KEY).apply();
    }

    public String pornDbKey() { return secrets.getString(PORNDB_KEY, ""); }
    public void setPornDbKey(String key) {
        secrets.edit().putString(PORNDB_KEY, key == null ? "" : key.trim()).apply();
    }

    // ------------------------------------------------------------------ Eporner

    /** The Eporner API: official, free, JSON. {@code order} is one of its documented sort names. */
    public static String epornerUrl(String query, String order, int rows) {
        return EPORNER_API + "?query=" + enc(query.isEmpty() ? "all" : query) + "&per_page=" + rows
                + "&page=1&thumbsize=big&order=" + enc(order) + "&gay=0&lq=0&format=json";
    }

    public static String epornerEmbed(String id) {
        return "https://www.eporner.com/embed/" + id + "/";
    }

    public static List<Movie> parseEporner(String json) {
        List<Movie> movies = new ArrayList<>();
        try {
            JSONArray rows = new JSONObject(json).getJSONArray("videos");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String id = row.optString("id"), title = MovieLibrary.cleanText(row.optString("title"));
                if (!id.matches("[A-Za-z0-9]{1,40}") || title.isEmpty()) continue;
                JSONObject thumb = row.optJSONObject("default_thumb");
                String image = thumb == null ? "" : thumb.optString("src");
                movies.add(new Movie(Movie.EPORNER, id, title, "", Math.max(0, row.optInt("length_sec") / 60), "",
                        true, "", genre(row.optString("keywords")), image));
            }
        } catch (Exception malformed) {
            // A broken answer shows no films from this source.
        }
        return movies;
    }

    /** The first few keywords, as the card's genre line. */
    static String genre(String keywords) {
        List<String> picks = new ArrayList<>();
        for (String word : keywords.split(",")) {
            String clean = word.trim();
            if (clean.length() >= 3 && clean.length() <= 20 && picks.size() < 3) picks.add(clean);
        }
        return String.join(" · ", picks);
    }

    // ------------------------------------------------------------------ Jellyfin

    public static String jellyfinListUrl(String base) {
        return base + "/Items?Recursive=true&IncludeItemTypes=Movie,Video&SortBy=DateCreated&SortOrder=Descending"
                + "&Limit=120&Fields=Overview,ProductionYear,OfficialRating,Genres";
    }

    public static String jellyfinStream(String base, String id, String key) {
        return base + "/Videos/" + id + "/stream?static=true&api_key=" + enc(key);
    }

    public static List<Movie> parseJellyfin(String json, String base) {
        List<Movie> movies = new ArrayList<>();
        try {
            JSONArray rows = new JSONObject(json).getJSONArray("Items");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String id = row.optString("Id"), title = MovieLibrary.cleanText(row.optString("Name"));
                if (!id.matches("[A-Za-z0-9]{8,64}") || title.isEmpty()) continue;
                int year = row.optInt("ProductionYear");
                int minutes = (int) (row.optLong("RunTimeTicks") / 600_000_000L);
                JSONArray genres = row.optJSONArray("Genres");
                String genre = genres != null && genres.length() > 0 ? genres.optString(0) : "";
                boolean hasImage = row.optJSONObject("ImageTags") != null && row.optJSONObject("ImageTags").has("Primary");
                String image = hasImage && base.startsWith("https://") ? base + "/Items/" + id + "/Images/Primary?maxWidth=480" : "";
                movies.add(new Movie(Movie.JELLYFIN, id, title, year > 0 ? String.valueOf(year) : "", minutes,
                        MovieLibrary.cleanText(row.optString("Overview")), true, row.optString("OfficialRating"),
                        genre, image));
            }
        } catch (Exception malformed) {
            // A broken answer shows no films from this source.
        }
        return movies;
    }

    // ------------------------------------------------------------------ Stash

    /** Stash answers GraphQL on GET too, so the shared download helper can read it. */
    public static String stashListUrl(String base) {
        String query = "{findScenes(filter:{per_page:120,sort:\"created_at\",direction:DESC})"
                + "{scenes{id title details date files{duration}}}}";
        return base + "/graphql?query=" + enc(query);
    }

    public static String stashStream(String base, String id, String key) {
        return base + "/scene/" + id + "/stream" + (key.isEmpty() ? "" : "?apikey=" + enc(key));
    }

    public static List<Movie> parseStash(String json) {
        List<Movie> movies = new ArrayList<>();
        try {
            JSONArray rows = new JSONObject(json).getJSONObject("data").getJSONObject("findScenes").getJSONArray("scenes");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String id = row.optString("id"), title = MovieLibrary.cleanText(row.optString("title"));
                if (!id.matches("[0-9]{1,12}") || title.isEmpty()) continue;
                String date = row.optString("date");
                JSONArray files = row.optJSONArray("files");
                double seconds = files != null && files.length() > 0 ? files.optJSONObject(0).optDouble("duration", 0) : 0;
                movies.add(new Movie(Movie.STASH, id, title, date.length() >= 4 ? date.substring(0, 4) : "",
                        (int) (seconds / 60), MovieLibrary.cleanText(row.optString("details")), true, "", "", ""));
            }
        } catch (Exception malformed) {
            // A broken answer shows no films from this source.
        }
        return movies;
    }

    // ------------------------------------------------------------------ ThePornDB

    public static String pornDbUrl(String title) {
        return PORNDB_API + "?q=" + enc(title) + "&per_page=1";
    }

    /** The first scene's description, or empty when ThePornDB has none or the answer is broken. */
    public static String parsePornDb(String json) {
        try {
            JSONArray data = new JSONObject(json).getJSONArray("data");
            if (data.length() == 0) return "";
            JSONObject scene = data.getJSONObject(0);
            return MovieLibrary.cleanText(scene.optString("description"));
        } catch (Exception malformed) {
            return "";
        }
    }

    public static Map<String, String> bearer(String key) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + key);
        headers.put("Accept", "application/json");
        return headers;
    }

    // ------------------------------------------------------------------ shared

    /** The server's own address only: http or https, a host, no credentials, no path or query. */
    public static boolean validServer(String value) {
        if (value == null || value.length() > 200) return false;
        try {
            URI uri = new URI(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null
                    && uri.getUserInfo() == null && uri.getQuery() == null && uri.getFragment() == null;
        } catch (Exception invalid) {
            return false;
        }
    }

    /** True for the embed host and its subdomains only, over https. */
    public static boolean embedHostAllowed(String url) {
        try {
            URI uri = new URI(url);
            String host = uri.getHost();
            if (host == null || !"https".equalsIgnoreCase(uri.getScheme())) return false;
            host = host.toLowerCase(Locale.ROOT);
            return host.equals("eporner.com") || host.endsWith(".eporner.com");
        } catch (Exception invalid) {
            return false;
        }
    }

    public static String cleanBase(String value) {
        String clean = value == null ? "" : value.trim();
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        return clean;
    }

    public static Map<String, String> serverHeaders(String type, String key) {
        if (key == null || key.isEmpty()) return Collections.emptyMap();
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(STASH.equals(type) ? "ApiKey" : "X-Emby-Token", key);
        return headers;
    }

    private static String enc(String value) {
        try {
            return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
