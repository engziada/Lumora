package com.firestick.aura.launcher.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import com.firestick.aura.launcher.R;
import com.firestick.aura.launcher.model.Movie;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Films for the Movies tab. Shelves come from Pluto TV's free On Demand categories, newest films
 * first and nothing older than {@value #OLDEST}. Where Pluto TV does not answer, the tab falls
 * back to feature films on the Internet Archive that their uploaders marked public domain.
 * Shelves stay cached for half a day; the player resumes where each film stopped.
 */
public final class MovieLibrary {
    public static final class Shelf {
        public final String key;
        public final int title;
        public final boolean mature;
        /** Archive search terms; empty for Pluto shelves. */
        final String query;
        /** Pluto On Demand category ID; empty for archive shelves. */
        final String category;
        /** Pluto titles to read; genre shelves read more and keep the newest. */
        final int size;
        final boolean newestFirst;
        /** Archive shelves list what was uploaded last instead of what was watched most. */
        final boolean recentlyAdded;

        Shelf(String key, int title, String query, boolean mature) {
            this(key, title, query, "", 0, false, mature, false);
        }

        private Shelf(String key, int title, String query, String category, int size, boolean newestFirst,
                      boolean mature) {
            this(key, title, query, category, size, newestFirst, mature, false);
        }

        private Shelf(String key, int title, String query, String category, int size, boolean newestFirst,
                      boolean mature, boolean recentlyAdded) {
            this.key = key;
            this.title = title;
            this.query = query;
            this.category = category;
            this.size = size;
            this.newestFirst = newestFirst;
            this.mature = mature;
            this.recentlyAdded = recentlyAdded;
        }

        static Shelf pluto(String key, int title, String category, int size, boolean newestFirst, boolean mature) {
            return new Shelf("pluto_" + key, title, "", category, size, newestFirst, mature);
        }

        public boolean isPluto() {
            return !category.isEmpty();
        }
    }

    /** A film started and not finished, with where it stopped. */
    public static final class Resume {
        public final Movie movie;
        public final long position, duration;

        Resume(Movie movie, long position, long duration) {
            this.movie = movie;
            this.position = position;
            this.duration = duration;
        }
    }

    public static final String PREFS = "movies";
    /** Only items marked public domain: the rest of feature_films may still be under copyright. */
    static final String BASE = "collection:feature_films AND mediatype:movies AND licenseurl:*publicdomain*";
    static final String MATURE = "(subject:(exploitation OR sexploitation OR erotic OR erotica OR nudist OR nudism"
            + " OR nudity OR nudie OR burlesque OR striptease OR \"adults only\" OR \"stag film\")"
            + " OR title:(nudist OR nudists OR nudism OR sex OR erotic OR burlesque OR striptease))";
    public static final List<Shelf> ARCHIVE_SHELVES = Collections.unmodifiableList(Arrays.asList(
            new Shelf("fresh", R.string.movies_fresh, "", "", 0, false, false, true),
            new Shelf("popular", R.string.movies_popular, "", false),
            new Shelf("noir", R.string.movies_noir, "subject:\"film noir\"", false),
            new Shelf("comedy", R.string.movies_comedy, "subject:comedy", false),
            new Shelf("horror", R.string.movies_horror, "subject:horror", false),
            new Shelf("scifi", R.string.movies_scifi, "subject:(\"science fiction\" OR \"sci-fi\" OR scifi)", false),
            new Shelf("western", R.string.movies_western, "subject:(western OR westerns)", false),
            new Shelf("action", R.string.movies_action, "subject:(action OR adventure)", false),
            new Shelf("romance", R.string.movies_romance, "subject:romance", false),
            new Shelf("drama", R.string.movies_drama, "subject:drama", false),
            new Shelf("mature", R.string.movies_mature, MATURE, true)));
    /** Pluto TV's US On Demand categories. A category Pluto removes leaves its shelf hidden. */
    public static final List<Shelf> PLUTO_SHELVES = Collections.unmodifiableList(Arrays.asList(
            Shelf.pluto("recent", R.string.movies_recent, "65e203ca66eec80008a0641a", 60, false, false),
            Shelf.pluto("trending", R.string.movies_trending, "606b3540ad13b100076f94e6", 60, false, false),
            Shelf.pluto("new", R.string.movies_new, "58c34fd4250dc501634e608b", 120, false, false),
            Shelf.pluto("top", R.string.movies_top, "58e1a299dca3c3a22fbd8319", 100, false, false),
            Shelf.pluto("action", R.string.movies_action, "6786c66957fff50008f97d76", 60, true, false),
            Shelf.pluto("thriller", R.string.movies_thriller, "592f622023f94c143e6e4dec", 200, true, false),
            Shelf.pluto("horror", R.string.movies_horror, "68dc2d1c1d26140175b98ac3", 60, true, false),
            Shelf.pluto("comedy", R.string.movies_comedy, "594dbf46a808923d4e1689fb", 200, true, false),
            Shelf.pluto("scifi", R.string.movies_scifi, "5b8eb1dfaff98879a8ee8ddf", 200, true, false),
            Shelf.pluto("crime", R.string.movies_crime, "5d4b47efc72321b15fa64a71", 200, true, false),
            Shelf.pluto("romance", R.string.movies_romance, "5b8ace7d913fbf798a080ce0", 200, true, false),
            Shelf.pluto("drama", R.string.movies_drama, "58c49d9d250dc501634e63d4", 200, true, false),
            Shelf.pluto("a24", R.string.movies_a24, "628bdd98fe79df0007c5a2c7", 80, true, false),
            Shelf.pluto("late", R.string.movies_mature, "5bbe7c9d74fb2e5d05a92c10", 150, true, true)));

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,99}");
    private static final Pattern YEAR = Pattern.compile("\\b(1[89]\\d\\d|20\\d\\d)\\b");
    /** Pluto slugs end in the release year and two counters: "house-of-gucci-2021-1-1". */
    private static final Pattern SLUG_YEAR = Pattern.compile("-((?:19|20)\\d\\d)-\\d+-\\d+$");
    private static final Pattern NAME_YEAR = Pattern.compile("\\(((?:19|20)\\d\\d)\\)\\s*$");
    private static final Pattern CLOCK = Pattern.compile("(\\d{1,3}):(\\d{2})(?::(\\d{2}))?");
    private static final Pattern HOURS = Pattern.compile("(\\d+)\\s*h");
    private static final Pattern MINUTES = Pattern.compile("(\\d+)\\s*m");
    private static final String HISTORY = "history", HIDDEN = "hidden";
    private static final int ROWS = 40, HISTORY_MAX = 200;
    /** Titles read from a source before the day's page is cut from them. */
    private static final int PAGE_ROWS = 120, PARSED_MAX = 240;
    /** Pluto films released before this year are left out: the tab is for recent films. */
    static final int OLDEST = 1990;
    private static final long FRESH_MS = 12L * 60L * 60L * 1000L;
    /** How long the films in memory are trusted before the cache on disk answers again. */
    private static final long MEMORY_MS = 30L * 60L * 1000L;

    /** A shelf's films and when they were read. */
    private static final class Cached {
        final List<Movie> movies;
        final long loadedAt;

        Cached(List<Movie> movies, long loadedAt) {
            this.movies = movies;
            this.loadedAt = loadedAt;
        }
    }

    private final File dir, cacheRoot;
    private final ExecutorService io = Executors.newFixedThreadPool(3);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, Cached> shelves = new HashMap<>();

    private final MovieSources sources;

    public MovieLibrary(Context context) {
        cacheRoot = context.getApplicationContext().getCacheDir();
        dir = new File(cacheRoot, "movies");
        sources = new MovieSources(context);
    }

    /** One source of films for a shelf: how to fetch it and how to read the answer. */
    static final class Part {
        final String key;
        final java.util.function.Supplier<byte[]> fetch;
        final java.util.function.Function<String, List<Movie>> parse;

        Part(String key, java.util.function.Supplier<byte[]> fetch, java.util.function.Function<String, List<Movie>> parse) {
            this.key = key;
            this.fetch = fetch;
            this.parse = parse;
        }
    }

    /** Calls back on the main thread with the shelf's films; empty when offline with no cache. */
    public void load(Shelf shelf, Consumer<List<Movie>> done) {
        load(shelf, false, done);
    }

    /**
     * Asks the source again, ignoring the films already in memory and on disk. The shelf keeps the
     * films it had when the source does not answer, so a refresh never empties a shelf.
     */
    public void refresh(Shelf shelf, Consumer<List<Movie>> done) {
        load(shelf, true, done);
    }

    private void load(Shelf shelf, boolean fresh, Consumer<List<Movie>> done) {
        long now = System.currentTimeMillis();
        Cached known = shelves.get(shelf.key);
        if (!fresh && known != null && now - known.loadedAt < MEMORY_MS) {
            done.accept(known.movies);
            return;
        }
        io.execute(() -> {
            List<Movie> movies = shelf.mature ? loadMature(shelf, fresh)
                    : fetchCached(new Part(shelf.key, () -> download(shelf), body -> parse(body, shelf)), shelf, fresh);
            List<Movie> result = movies;
            long loadedAt = System.currentTimeMillis();
            main.post(() -> {
                if (!result.isEmpty()) shelves.put(shelf.key, new Cached(result, loadedAt));
                done.accept(result);
            });
        });
    }

    /** One part's films from disk when fresh enough, else from its source, keeping the last answer on failure. */
    private List<Movie> fetchCached(Part part, Shelf shelf, boolean fresh) {
        File file = new File(dir, part.key + ".json");
        List<Movie> movies = Collections.emptyList();
        if (!fresh && file.exists() && System.currentTimeMillis() - file.lastModified() < FRESH_MS) {
            movies = readPart(file, part, shelf);
        }
        if (movies.isEmpty()) {
            byte[] body = part.fetch.get();
            movies = body == null ? Collections.emptyList()
                    : part.parse.apply(new String(body, StandardCharsets.UTF_8));
            if (!movies.isEmpty()) Http.writeFile(file, body);
            else if (file.exists()) movies = readPart(file, part, shelf);
        }
        return movies;
    }

    private static List<Movie> readPart(File file, Part part, Shelf shelf) {
        byte[] data = Http.readFile(file);
        return data == null ? Collections.emptyList()
                : part.parse.apply(new String(data, StandardCharsets.UTF_8));
    }

    /**
     * The 18+ shelf: its own films plus whatever extra sources are switched on, fetched side by side
     * and dealt out one from each in turn, so no single source fills the whole shelf.
     */
    private List<Movie> loadMature(Shelf shelf, boolean fresh) {
        List<Part> parts = new ArrayList<>();
        parts.add(new Part(shelf.key, () -> download(shelf), body -> parse(body, shelf)));
        parts.addAll(extraParts());
        if (parts.size() == 1) return fetchCached(parts.get(0), shelf, fresh);
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, parts.size()));
        List<List<Movie>> lists = new ArrayList<>();
        try {
            List<java.util.concurrent.Callable<List<Movie>>> jobs = new ArrayList<>();
            for (Part part : parts) jobs.add(() -> fetchCached(part, shelf, fresh));
            for (java.util.concurrent.Future<List<Movie>> answer : pool.invokeAll(jobs, 40, java.util.concurrent.TimeUnit.SECONDS)) {
                try {
                    lists.add(answer.get());
                } catch (Exception failed) {
                    // A source that fails or times out adds nothing; the others still show.
                }
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } finally {
            pool.shutdownNow();
        }
        return interleave(lists, MIX_MAX * 4);
    }

    static final int MIX_MAX = 120;

    /** Takes one film from each list in turn, skipping a film an earlier list already had. */
    static List<Movie> interleave(List<List<Movie>> lists, int max) {
        List<Movie> mixed = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int round = 0; mixed.size() < max; round++) {
            boolean any = false;
            for (List<Movie> list : lists) {
                if (round >= list.size()) continue;
                any = true;
                Movie movie = list.get(round);
                if (seen.add(movie.source + ":" + movie.id) && mixed.size() < max) mixed.add(movie);
            }
            if (!any) break;
        }
        return mixed;
    }

    /** The extra 18+ sources the user has on: Eporner, deeper archive shelves, and his own server. */
    private List<Part> extraParts() {
        List<Part> parts = new ArrayList<>();
        if (sources.eporner()) {
            String[][] eporner = {{"top-weekly", ""}, {"top-rated", "vintage"}, {"most-popular", "classic"}};
            for (String[] pick : eporner) {
                String url = MovieSources.epornerUrl(pick[1], pick[0], 60);
                parts.add(new Part("eporner_" + pick[0] + "_" + pick[1],
                        () -> Http.getBounded(url, 8000, 15000, 2 * 1024 * 1024), MovieSources::parseEporner));
            }
        }
        if (sources.archiveDeep()) {
            String[][] deeper = {{"adults", "subject:(adult OR \"adults only\" OR nudity OR \"exploitation film\")"},
                    {"burlesque", "subject:(burlesque OR striptease OR \"pin-up\")"},
                    {"nudist", "subject:(nudist OR nudism OR naturist)"},
                    {"sexploitation", "subject:(sexploitation OR exploitation OR \"grindhouse\")"},
                    {"described", "description:(nudity OR nudist OR \"adults only\" OR striptease OR erotic OR sexploitation)"}};
            for (String[] pick : deeper) {
                Shelf part = new Shelf("archive_deep_" + pick[0], 0, pick[1], "", 0, false, true, pick[0].equals("adults"));
                parts.add(new Part(part.key, () -> download(part), body -> parse(body, part)));
            }
        }
        if (sources.serverReady()) {
            String base = MovieSources.cleanBase(sources.serverUrl()), type = sources.serverType();
            String url = MovieSources.JELLYFIN.equals(type) ? MovieSources.jellyfinListUrl(base) : MovieSources.stashListUrl(base);
            java.util.Map<String, String> headers = MovieSources.serverHeaders(type, sources.serverKey());
            parts.add(new Part(type + "_" + sha8(base),
                    () -> Http.getBounded(url, 5000, 15000, 4 * 1024 * 1024, headers),
                    body -> MovieSources.JELLYFIN.equals(type) ? MovieSources.parseJellyfin(body, base) : MovieSources.parseStash(body)));
        }
        return parts;
    }

    private static String sha8(String value) {
        return Http.sha1(value).substring(0, 8);
    }

    /** A description from ThePornDB for a film that has none; calls back on the main thread, "" when none. */
    public void describe(Movie movie, Consumer<String> done) {
        String key = sources.pornDbKey();
        if (key.isEmpty()) return;
        io.execute(() -> {
            File file = new File(dir, "porndb_" + sha8(movie.title.toLowerCase(Locale.ROOT)) + ".txt");
            byte[] kept = Http.readFile(file);
            String text;
            if (kept != null) {
                text = new String(kept, StandardCharsets.UTF_8);
            } else {
                byte[] body = Http.getBounded(MovieSources.pornDbUrl(movie.title), 8000, 15000, 512 * 1024,
                        MovieSources.bearer(key));
                if (body == null) return;
                text = MovieSources.parsePornDb(new String(body, StandardCharsets.UTF_8));
                Http.writeFile(file, text.getBytes(StandardCharsets.UTF_8));
            }
            String result = text;
            if (!result.isEmpty()) main.post(() -> done.accept(result));
        });
    }

    private byte[] download(Shelf shelf) {
        if (!shelf.isPluto()) return Http.getBounded(searchUrl(shelf, PAGE_ROWS), 8000, 15000, 2 * 1024 * 1024);
        PlutoSession session = PlutoSession.get(cacheRoot);
        return session == null ? null : session.fetch(session.vod + "/v4/vod/categories/" + shelf.category
                + "/items?offset=" + pageSize(shelf) + "&page=1", 4 * 1024 * 1024);
    }

    /** Pluto's offset parameter sets how many titles come back, so ask for more than one page. */
    private static int pageSize(Shelf shelf) {
        return Math.min(Math.max(shelf.size * 2, PAGE_ROWS), PARSED_MAX);
    }

    private static final Pattern MONO = Pattern.compile(
            "(?i)(?:\\b(?:black[\\s-]*(?:and|&|/)[\\s-]*white|b\\s*[&/]\\s*w|monochrome|gr[ae]yscale)\\b|أبيض وأسود)");

    static boolean monochrome(String text) {
        return text != null && MONO.matcher(text).find();
    }

    private static boolean monochrome(JSONObject row) {
        for (String key : Arrays.asList("color", "colour", "colorFormat", "colorType", "colorInfo")) {
            String value = row.optString(key);
            if (monochrome(value) || value.equalsIgnoreCase("bw")) return true;
        }
        return row.optBoolean("blackAndWhite") || row.optBoolean("isBlackAndWhite");
    }

    public static boolean excluded(Movie movie, Set<String> excluded) {
        return excluded.contains(movie.id) || excluded.contains(movie.key())
                || monochrome(movie.title) || monochrome(movie.description) || monochrome(movie.genre);
    }

    /** Shuffle the full cached pool before filtering. A removal promotes the next eligible card. */
    public static List<Movie> page(List<Movie> pool, Set<String> excluded, long seed, boolean mature) {
        List<Movie> deck = new ArrayList<>(pool);
        Collections.shuffle(deck, new Random(seed));
        List<Movie> page = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Movie movie : deck) {
            if (excluded(movie, excluded) || !seen.add(movie.key())) continue;
            page.add(movie);
            if (page.size() == (mature ? MIX_MAX : ROWS)) break;
        }
        return page;
    }

    /** Finds a stream for the film; calls back on the main thread with its URL, or null. */
    public void resolve(Movie movie, Consumer<String> done) {
        io.execute(() -> {
            String url;
            if (Movie.EPORNER.equals(movie.source)) {
                url = MovieSources.epornerEmbed(movie.id);
            } else if (Movie.JELLYFIN.equals(movie.source) || Movie.STASH.equals(movie.source)) {
                url = sources.personalStream(movie);
            } else if (movie.isPluto()) {
                PlutoSession session = PlutoSession.get(cacheRoot);
                url = session == null || !ID.matcher(movie.id).matches() ? null : session.playUrl(movie.id);
            } else {
                byte[] body = Http.getBounded("https://archive.org/metadata/" + movie.id + "/files",
                        8000, 15000, 4 * 1024 * 1024);
                url = body == null ? null : pickVideo(movie.id, new String(body, StandardCharsets.UTF_8));
            }
            main.post(() -> done.accept(url));
        });
    }

    public void shutdown() {
        io.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    static List<Movie> parse(String json, Shelf shelf) {
        return shelf.isPluto() ? parsePluto(json, shelf) : parseSearch(json, shelf.mature);
    }

    /**
     * Films from one Pluto On Demand category: series, titles released before {@value #OLDEST}
     * and, outside the 18+ shelf, NC-17 titles are left out. Genre shelves put the newest first.
     */
    static List<Movie> parsePluto(String json, Shelf shelf) {
        List<Movie> movies = new ArrayList<>();
        try {
            JSONArray items = new JSONObject(json).getJSONArray("items");
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null || monochrome(item) || !"movie".equals(item.optString("type"))) continue;
                String id = item.optString("_id"), title = cleanText(item.optString("name"));
                if (!ID.matcher(id).matches() || title.isEmpty() || !seen.add(id)) continue;
                String rating = item.optString("rating").trim();
                if (!shelf.mature && rating.equalsIgnoreCase("NC-17")) continue;
                if (rating.equalsIgnoreCase("Not Rated")) rating = "NR";
                String year = plutoYear(item.optString("slug"), title);
                if (!year.isEmpty() && Integer.parseInt(year) < OLDEST) continue;
                long length = item.optLong("originalContentDuration");
                int minutes = (int) Math.round(length / 60_000.0);
                String description = item.optString("description");
                if (description.isEmpty()) description = item.optString("summary");
                movies.add(new Movie(Movie.PLUTO, id, title, year, minutes > 0 && minutes <= 600 ? minutes : 0,
                        cleanText(description), shelf.mature, rating.length() <= 8 ? rating : "",
                        cleanText(item.optString("genre")), plutoImage(item)));
            }
        } catch (Exception malformed) {
            // A broken answer shows no films; the shelf stays hidden.
        }
        // Stable: films from the same year keep Pluto's order, and films with no year go last.
        if (shelf.newestFirst) movies.sort((a, b) -> b.year.compareTo(a.year));
        return movies.size() > PARSED_MAX ? new ArrayList<>(movies.subList(0, PARSED_MAX)) : movies;
    }

    static String plutoYear(String slug, String title) {
        Matcher match = SLUG_YEAR.matcher(slug == null ? "" : slug);
        if (match.find()) return match.group(1);
        match = NAME_YEAR.matcher(title == null ? "" : title);
        return match.find() ? match.group(1) : "";
    }

    /** Pluto's 16:9 key art, which carries the title, asked for at card size. */
    private static String plutoImage(JSONObject item) {
        String url = path(item.optJSONObject("poster16_9"));
        JSONArray covers = item.optJSONArray("covers");
        for (int i = 0; url.isEmpty() && covers != null && i < covers.length(); i++) {
            JSONObject cover = covers.optJSONObject(i);
            if (cover != null && "16:9".equals(cover.optString("aspectRatio"))) url = cover.optString("url");
        }
        if (url.isEmpty()) url = path(item.optJSONObject("featuredImage"));
        if (!url.startsWith("https://images.pluto.tv/")) return "";
        int query = url.indexOf('?');
        return (query < 0 ? url : url.substring(0, query)) + "?fill=blur&fit=fill&fm=jpg&q=75&w=480&h=270";
    }

    private static String path(JSONObject image) {
        return image == null ? "" : image.optString("path");
    }

    static String searchUrl(Shelf shelf, int rows) {
        String query = BASE + (shelf.query.isEmpty() ? "" : " AND " + shelf.query)
                + (shelf.mature ? "" : " AND NOT " + MATURE);
        return "https://archive.org/advancedsearch.php?q=" + encode(query)
                + "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=year&fl%5B%5D=runtime&fl%5B%5D=description&fl%5B%5D=color"
                + "&sort%5B%5D=" + (shelf.recentlyAdded ? "addeddate+desc" : "downloads+desc")
                + "&rows=" + rows + "&output=json";
    }

    public static List<Movie> parseSearch(String json, boolean mature) {
        List<Movie> movies = new ArrayList<>();
        try {
            JSONArray docs = new JSONObject(json).getJSONObject("response").getJSONArray("docs");
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < docs.length(); i++) {
                JSONObject doc = docs.optJSONObject(i);
                if (doc == null || monochrome(doc)) continue;
                String id = doc.optString("identifier"), title = cleanText(text(doc, "title"));
                if (!ID.matcher(id).matches() || title.isEmpty() || !seen.add(id)) continue;
                Matcher year = YEAR.matcher(text(doc, "year"));
                movies.add(new Movie(id, title, year.find() ? year.group(1) : "", minutes(text(doc, "runtime")),
                        cleanText(text(doc, "description")), mature));
            }
        } catch (Exception malformed) {
            // A broken answer shows no films; the shelf stays hidden.
        }
        return movies;
    }

    /** Archive fields hold a string, a number or a list of strings. */
    private static String text(JSONObject doc, String key) {
        Object value = doc.opt(key);
        if (value instanceof JSONArray) {
            JSONArray parts = (JSONArray) value;
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < parts.length(); i++) joined.append(i == 0 ? "" : " ").append(parts.optString(i));
            return joined.toString();
        }
        return value == null || value == JSONObject.NULL ? "" : value.toString();
    }

    /** Plain text from the archive's HTML descriptions, cut to a few lines. */
    static String cleanText(String html) {
        if (html == null) return "";
        String text = html.replaceAll("<[^>]*>", " ").replace("&nbsp;", " ").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&").replaceAll("\\s+", " ").trim();
        return text.length() > 600 ? text.substring(0, 599).trim() + "\u2026" : text;
    }

    /** Minutes from free-form running times: "67 min", "1:31:44", "1h 30m" or "95". 0 when unclear. */
    static int minutes(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        int total = 0;
        try {
            Matcher clock = CLOCK.matcher(value), hours = HOURS.matcher(value), mins = MINUTES.matcher(value);
            boolean hasHours = hours.find(), hasMinutes = mins.find();
            if (clock.find()) {
                int first = Integer.parseInt(clock.group(1)), second = Integer.parseInt(clock.group(2));
                // h:mm:ss, or h:mm for a short first part (features run past an hour), else mm:ss.
                if (clock.group(3) != null) total = first * 60 + second + (Integer.parseInt(clock.group(3)) >= 30 ? 1 : 0);
                else total = first < 10 ? first * 60 + second : first + (second >= 30 ? 1 : 0);
            } else if (hasHours && hasMinutes && mins.start() > hours.start()) {
                total = Integer.parseInt(hours.group(1)) * 60 + Integer.parseInt(mins.group(1));
            } else if (hasMinutes) {
                total = Integer.parseInt(mins.group(1));
            } else if (hasHours) {
                total = Integer.parseInt(hours.group(1)) * 60;
            } else if (value.matches("\\d{2,3}")) {
                total = Integer.parseInt(value);
            }
        } catch (NumberFormatException tooLong) {
            return 0;
        }
        return total > 0 && total <= 600 ? total : 0;
    }

    /** The archive's H.264 copy plays on every Fire TV; MPEG-2, Ogg and DivX often do not. */
    static String pickVideo(String id, String filesJson) {
        if (!ID.matcher(id).matches()) return null;
        String best = null;
        int bestRank = Integer.MAX_VALUE;
        try {
            JSONObject root = new JSONObject(filesJson);
            JSONArray files = root.has("result") ? root.getJSONArray("result") : root.getJSONArray("files");
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) continue;
                String name = file.optString("name"), format = file.optString("format").toLowerCase(Locale.ROOT);
                if (!name.toLowerCase(Locale.ROOT).endsWith(".mp4") || name.contains("..")) continue;
                int rank = format.equals("h.264") ? 0 : format.equals("mpeg4") ? 1 : format.startsWith("h.264") ? 2
                        : format.equals("512kb mpeg4") ? 3 : 4;
                if (rank < bestRank) {
                    bestRank = rank;
                    best = name;
                }
            }
        } catch (Exception malformed) {
            return null;
        }
        if (best == null) return null;
        StringBuilder path = new StringBuilder("https://archive.org/download/").append(id);
        for (String part : best.split("/")) path.append('/').append(encode(part).replace("+", "%20"));
        return path.toString();
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    // ------------------------------------------------------------------ resume

    public static List<Resume> history(SharedPreferences prefs) {
        return parseHistory(historyText(prefs));
    }

    /** The stored list as text; it changes whenever a film starts, stops or ends. */
    public static String historyText(SharedPreferences prefs) {
        return prefs.getString(HISTORY, "[]");
    }

    public static long resumeAt(SharedPreferences prefs, String id) {
        for (Resume entry : history(prefs)) if (entry.movie.key().equals(id) || entry.movie.id.equals(id)) return entry.position;
        return 0;
    }

    /** A film watched to its closing credits; it leaves every shelf. */
    public static boolean finished(long position, long duration) {
        return duration > 0 && position >= duration * 0.95;
    }

    public static void remember(SharedPreferences prefs, Movie movie, long position, long duration) {
        if (position <= 0 || excluded(movie, hidden(prefs))) return;
        SharedPreferences.Editor edit = prefs.edit()
                .putString(HISTORY, remember(prefs.getString(HISTORY, "[]"), movie, position, duration));
        if (finished(position, duration)) edit.putStringSet(HIDDEN, withId(hidden(prefs), movie.key()));
        edit.apply();
    }

    /** The film played to the end: off Continue watching and off every shelf. */
    public static void finish(SharedPreferences prefs, Movie movie) {
        hide(prefs, movie);
    }

    /** Takes the film off Continue watching and every shelf until {@link #showHidden} is called. */
    public static void hide(SharedPreferences prefs, Movie movie) {
        prefs.edit().putString(HISTORY, remember(prefs.getString(HISTORY, "[]"), movie, 0, 0))
                .putStringSet(HIDDEN, withId(hidden(prefs), movie.key())).apply();
    }

    public static Set<String> hidden(SharedPreferences prefs) {
        return new HashSet<>(prefs.getStringSet(HIDDEN, Collections.emptySet()));
    }

    /** Brings back every film taken off the shelves; returns how many came back. */
    public static int showHidden(SharedPreferences prefs) {
        int count = hidden(prefs).size();
        prefs.edit().remove(HIDDEN).apply();
        return count;
    }

    /** The shelf's films without the hidden and finished ones. */
    public static List<Movie> visible(List<Movie> movies, Set<String> hidden) {
        List<Movie> shown = new ArrayList<>(movies.size());
        for (Movie movie : movies) if (!excluded(movie, hidden)) shown.add(movie);
        return shown;
    }

    private static Set<String> withId(Set<String> ids, String id) {
        ids.add(id);
        return ids;
    }

    /**
     * Puts the film first when playback has started and before the closing credits;
     * otherwise it leaves the list. Keeps the latest {@value #HISTORY_MAX}.
     */
    static String remember(String json, Movie movie, long position, long duration) {
        JSONArray next = new JSONArray();
        boolean finished = finished(position, duration);
        try {
            if (position > 0 && !finished) {
                next.put(toJson(movie).put("position", position).put("duration", Math.max(0L, duration)));
            }
            JSONArray old = new JSONArray(json);
            for (int i = 0; i < old.length() && next.length() < HISTORY_MAX; i++) {
                JSONObject entry = old.optJSONObject(i);
                if (entry != null && !(movie.id.equals(entry.optString("id"))
                        && movie.source.equals(entry.optString("source", Movie.ARCHIVE)))) next.put(entry);
            }
        } catch (Exception malformed) {
            // A damaged list starts over with this film.
        }
        return next.toString();
    }

    static List<Resume> parseHistory(String json) {
        List<Resume> entries = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(json);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                Movie movie = row == null ? null : fromJson(row);
                if (movie != null) entries.add(new Resume(movie, row.optLong("position"), row.optLong("duration")));
            }
        } catch (Exception malformed) {
            // Nothing to resume.
        }
        return entries;
    }

    public static JSONObject toJson(Movie movie) {
        try {
            return new JSONObject().put("source", movie.source).put("id", movie.id).put("title", movie.title)
                    .put("year", movie.year).put("minutes", movie.minutes).put("description", movie.description)
                    .put("mature", movie.mature).put("rating", movie.rating).put("genre", movie.genre)
                    .put("image", movie.image);
        } catch (org.json.JSONException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static Movie fromJson(String json) {
        try {
            return json == null ? null : fromJson(new JSONObject(json));
        } catch (Exception malformed) {
            return null;
        }
    }

    /** Entries saved before Pluto films existed have no source and are archive films. */
    static Movie fromJson(JSONObject row) {
        String id = row.optString("id"), title = row.optString("title"), image = row.optString("image");
        if (!ID.matcher(id).matches() || title.isEmpty()) return null;
        return new Movie(row.optString("source", Movie.ARCHIVE), id, title, row.optString("year"), row.optInt("minutes"),
                row.optString("description"), row.optBoolean("mature"), row.optString("rating"), row.optString("genre"),
                image.startsWith("https://") ? image : "");
    }
}
