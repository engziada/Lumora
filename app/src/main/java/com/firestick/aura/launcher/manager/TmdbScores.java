package com.firestick.aura.launcher.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import com.firestick.aura.launcher.BuildConfig;
import com.firestick.aura.launcher.ui.RatingBadge;
import com.firestick.aura.launcher.ui.ScoreBadge;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * TMDB scores, such as 8.4, for the films and programmes the guide and the movie shelves show.
 * The key is handed to the build (CI keeps it as a repository secret) and never lives in the
 * source; a build without it looks every score up as "unknown" and shows no badge at all.
 * {@link #cached} answers from memory or the kept file without blocking, {@link #request} fills
 * them in the background, and {@link #bind} keeps a view in step while it is still showing the
 * same title.
 */
public final class TmdbScores {
    /** A score stays useful for a month; a title TMDB does not know is tried again in a few days. */
    static final long HIT_MS = 30L * 24L * 60L * 60L * 1000L;
    static final long MISS_MS = 3L * 24L * 60L * 60L * 1000L;
    /** Fewer votes than this and the average is noise from a handful of people. */
    static final int MIN_VOTES = 20;
    private static final String PREFS = "tmdb_scores";
    /** Prefix of the kept age ratings; a normalized title never holds a bar, so keys cannot clash. */
    private static final String CERT_PREFIX = "c|";
    private static final int TIMEOUT_MS = 4000;
    private static final int MAX_BYTES = 256 * 1024;
    /** Lookups in flight at once; the guide asks for dozens of titles at a time. */
    private static final int LANES = 4;

    private static TmdbScores instance;

    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newFixedThreadPool(LANES);
    /** Normalized title to score, or to "" when TMDB knows no such film. */
    private final Map<String, String> memory = new ConcurrentHashMap<>();
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    /** Normalized title to its US age rating such as "TV-14", or to "" when TMDB lists none. */
    private final Map<String, String> certs = new ConcurrentHashMap<>();
    /** Titles already looked up in this session, so a title TMDB lacks is not asked for again. */
    private final Set<String> looked = ConcurrentHashMap.newKeySet();
    /** Views waiting on a lookup, so the badge can appear without rebinding the row. */
    private final Map<TextView, Bound> bound = new WeakHashMap<>();
    private final boolean enabled;

    private static final class Bound {
        final String key;
        final CharSequence base;
        /** True for a view that gets the score; false for one that gets the age rating in front. */
        final boolean score;

        Bound(String key, CharSequence base, boolean score) {
            this.key = key;
            this.base = base;
            this.score = score;
        }
    }

    private TmdbScores(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        enabled = !BuildConfig.TMDB_KEY.isEmpty();
    }

    public static synchronized TmdbScores get(Context context) {
        if (instance == null) instance = new TmdbScores(context);
        return instance;
    }

    /** False when the build carries no key: every lookup answers "unknown" and nothing is drawn. */
    public boolean enabled() {
        return enabled;
    }

    /** The score as "8.4", or null while it is unknown. Never blocks. */
    public String cached(String title) {
        if (!enabled) return null;
        String key = key(title);
        if (key.isEmpty()) return null;
        String hit = memory.get(key);
        if (hit == null) {
            String kept = prefs.getString(key, null);
            if (kept == null) return null;
            int cut = kept.lastIndexOf('|');
            if (cut < 0) return null;
            long at;
            try {
                at = Long.parseLong(kept.substring(cut + 1));
            } catch (NumberFormatException bad) {
                return null;
            }
            String score = kept.substring(0, cut);
            if (!fresh(score, at, System.currentTimeMillis())) return null;
            hit = score;
            memory.put(key, hit);
        }
        return hit.isEmpty() ? null : hit;
    }

    /** True while the kept answer for this score is still worth showing. */
    static boolean fresh(String score, long savedAt, long now) {
        long age = now - savedAt;
        if (age < 0) return true;
        return age < (score.isEmpty() ? MISS_MS : HIT_MS);
    }

    /**
     * The US age rating such as "TV-14" or "PG-13", or null while it is unknown or TMDB lists none.
     * Never blocks.
     */
    public String cert(String title) {
        if (!enabled) return null;
        String key = key(title);
        if (key.isEmpty()) return null;
        String hit = certs.get(key);
        if (hit == null) {
            String kept = prefs.getString(CERT_PREFIX + key, null);
            if (kept == null) return null;
            int cut = kept.lastIndexOf('|');
            if (cut < 0) return null;
            long at;
            try {
                at = Long.parseLong(kept.substring(cut + 1));
            } catch (NumberFormatException bad) {
                return null;
            }
            String rating = kept.substring(0, cut);
            if (!fresh(rating, at, System.currentTimeMillis())) return null;
            hit = rating;
            certs.put(key, hit);
        }
        return hit.isEmpty() ? null : hit;
    }

    /** True once this title has been looked up, whether or not TMDB knew it. */
    public boolean settled(String title) {
        return looked.contains(key(title));
    }

    /**
     * Looks the title's score and age rating up when they are not known yet, then runs
     * {@code done} on the main thread once an answer has arrived.
     */
    public void request(String title, Runnable done) {
        if (!enabled) return;
        String key = key(title);
        if (key.isEmpty()) return;
        if (looked.contains(key)) return;
        if (memory.containsKey(key) && certs.containsKey(key)) {
            looked.add(key);
            return;
        }
        if (!inFlight.add(key)) return;
        final String query = title.trim();
        try {
            worker.execute(() -> {
                String score = "", cert = "";
                boolean answered = false;
                try {
                    String[] found = fetch(query);
                    score = found[0];
                    cert = found[1];
                    answered = true;
                } catch (IOException | RuntimeException offline) {
                    // Left unknown; the next look at this row tries again.
                    score = "";
                    cert = "";
                } finally {
                    inFlight.remove(key);
                }
                long now = System.currentTimeMillis();
                if (!score.isEmpty()) {
                    memory.put(key, score);
                    prefs.edit().putString(key, score + "|" + now).apply();
                }
                if (answered) {
                    certs.put(key, cert);
                    looked.add(key);
                    prefs.edit().putString(CERT_PREFIX + key, cert + "|" + now).apply();
                }
                final String foundScore = score, foundCert = cert;
                main.post(() -> {
                    applyBound(key, foundScore, foundCert);
                    if (done != null) done.run();
                });
            });
        } catch (RejectedExecutionException shuttingDown) {
            inFlight.remove(key);
        }
    }

    /**
     * Sets {@code base} on the view with the score beside it, and puts the badge in as soon as the
     * lookup answers, as long as the view is still showing this title.
     */
    public void bind(TextView view, String title, CharSequence base) {
        if (view == null) return;
        String key = key(title);
        String score = cached(title);
        if (score != null || key.isEmpty()) {
            bound.remove(view);
            view.setText(score == null ? base : ScoreBadge.append(view.getContext(), base, score));
            return;
        }
        view.setText(base);
        bound.put(view, new Bound(key, base, true));
        request(title, null);
    }

    /** The same title with its score beside it, for callers that set their own text. */
    public CharSequence decorate(Context context, String title, CharSequence base) {
        String score = cached(title);
        return score == null ? base : ScoreBadge.append(context, base, score);
    }

    /**
     * Sets {@code base} on the view with its age rating as a tag in front: {@code given} when the
     * source already rated the title, else TMDB's rating, which appears as soon as it is looked up.
     * No score is drawn here, so a row or a card costs no score lookup of its own.
     */
    public void bindRating(TextView view, String title, CharSequence base, String given) {
        if (view == null) return;
        String own = given == null ? "" : given.trim();
        if (!own.isEmpty()) {
            bound.remove(view);
            view.setText(RatingBadge.prepend(view.getContext(), base, own));
            return;
        }
        String key = key(title);
        String cert = cert(title);
        if (cert != null) {
            bound.remove(view);
            view.setText(RatingBadge.prepend(view.getContext(), base, cert));
            return;
        }
        view.setText(base);
        if (!enabled || key.isEmpty() || looked.contains(key)) {
            bound.remove(view);
            return;
        }
        bound.put(view, new Bound(key, base, false));
        request(title, null);
    }

    private void applyBound(String key, String score, String cert) {
        if (bound.isEmpty()) return;
        List<TextView> ready = new ArrayList<>();
        for (Map.Entry<TextView, Bound> entry : bound.entrySet()) {
            if (entry.getValue().key.equals(key)) ready.add(entry.getKey());
        }
        for (TextView view : ready) {
            Bound state = bound.remove(view);
            if (state == null) continue;
            if (state.score) {
                if (!score.isEmpty()) view.setText(ScoreBadge.append(view.getContext(), state.base, score));
            } else if (!cert.isEmpty()) {
                view.setText(RatingBadge.prepend(view.getContext(), state.base, cert));
            }
        }
    }

    /** The lookup key: the title without its year, punctuation or case. */
    static String key(String title) {
        if (title == null) return "";
        String flat = title.toLowerCase(Locale.ROOT).replaceAll("\\(\\s*(19|20)\\d{2}\\s*\\)", " ")
                .replaceAll("\\b(19|20)\\d{2}\\b", " ").replaceAll("[^a-z0-9]+", " ").trim();
        return flat.length() > 80 ? flat.substring(0, 80).trim() : flat;
    }

    private static final String API = "https://api.themoviedb.org/3/";

    /** The score and the US age rating of a title, each "" when unknown. */
    private String[] fetch(String title) throws IOException {
        String query = URLEncoder.encode(title, "UTF-8");
        String movies = read(API + "search/movie?api_key=" + BuildConfig.TMDB_KEY + "&language=en-US&query=" + query);
        String score = best(movies, title);
        String id = idOf(movies, title);
        boolean show = false;
        if (score.isEmpty() || id.isEmpty()) {
            String shows = read(API + "search/tv?api_key=" + BuildConfig.TMDB_KEY + "&language=en-US&query=" + query);
            String showScore = best(shows, title);
            String showId = idOf(shows, title);
            if (score.isEmpty() && !showScore.isEmpty()) {
                score = showScore;
                id = showId;
                show = true;
            } else if (id.isEmpty()) {
                id = showId;
                show = !showId.isEmpty();
            }
        }
        String cert = "";
        if (!id.isEmpty()) {
            cert = show ? showCert(read(API + "tv/" + id + "/content_ratings?api_key=" + BuildConfig.TMDB_KEY))
                    : filmCert(read(API + "movie/" + id + "/release_dates?api_key=" + BuildConfig.TMDB_KEY));
        }
        return new String[]{score, cert};
    }

    private static String read(String address) throws IOException {
        HttpURLConnection link = (HttpURLConnection) new URL(address).openConnection();
        try {
            link.setConnectTimeout(TIMEOUT_MS);
            link.setReadTimeout(TIMEOUT_MS);
            link.setRequestProperty("Accept", "application/json");
            int code = link.getResponseCode();
            if (code == 429 || code >= 500) throw new IOException("TMDB answered " + code);
            if (code != 200) return "";
            try (InputStream in = link.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                    if (out.size() > MAX_BYTES) break;
                }
                return out.toString("UTF-8");
            }
        } finally {
            link.disconnect();
        }
    }

    /**
     * The score from a search answer: the first result whose title matches once normalized, else
     * the best voted result. "" when nothing has enough votes to be worth showing.
     */
    static String best(String json, String title) {
        if (json == null || json.isEmpty()) return "";
        String wanted = key(title);
        try {
            JSONArray results = new JSONObject(json).optJSONArray("results");
            if (results == null) return "";
            double fallback = 0;
            for (int i = 0; i < results.length(); i++) {
                JSONObject film = results.optJSONObject(i);
                if (film == null) continue;
                int votes = film.optInt("vote_count", 0);
                double average = film.optDouble("vote_average", 0);
                if (votes < MIN_VOTES || average <= 0) continue;
                String name = film.optString("title", film.optString("name", ""));
                if (key(name).equals(wanted)) return format(average);
                if (average > fallback) fallback = average;
            }
            return fallback > 0 ? format(fallback) : "";
        } catch (org.json.JSONException broken) {
            return "";
        }
    }

    /**
     * The TMDB id of the title a search answer is about: the first result whose title matches once
     * normalized, even with few votes, else the best voted result. "" when there is none.
     */
    static String idOf(String json, String title) {
        if (json == null || json.isEmpty()) return "";
        String wanted = key(title);
        try {
            JSONArray results = new JSONObject(json).optJSONArray("results");
            if (results == null) return "";
            long fallback = 0;
            double top = 0;
            for (int i = 0; i < results.length(); i++) {
                JSONObject film = results.optJSONObject(i);
                if (film == null) continue;
                long id = film.optLong("id", 0);
                if (id <= 0) continue;
                String name = film.optString("title", film.optString("name", ""));
                if (key(name).equals(wanted)) return String.valueOf(id);
                double average = film.optDouble("vote_average", 0);
                if (film.optInt("vote_count", 0) >= MIN_VOTES && average > top) {
                    top = average;
                    fallback = id;
                }
            }
            return fallback > 0 ? String.valueOf(fallback) : "";
        } catch (org.json.JSONException broken) {
            return "";
        }
    }

    /** The US certification of a film's release dates, such as "PG-13"; the theatrical one wins. */
    static String filmCert(String json) {
        if (json == null || json.isEmpty()) return "";
        try {
            JSONArray countries = new JSONObject(json).optJSONArray("results");
            for (int i = 0; countries != null && i < countries.length(); i++) {
                JSONObject country = countries.optJSONObject(i);
                if (country == null || !"US".equals(country.optString("iso_3166_1"))) continue;
                JSONArray dates = country.optJSONArray("release_dates");
                String any = "";
                for (int j = 0; dates != null && j < dates.length(); j++) {
                    JSONObject date = dates.optJSONObject(j);
                    if (date == null) continue;
                    String rating = ProgramRatings.clean(date.optString("certification"));
                    if (rating.isEmpty()) continue;
                    if (date.optInt("type", 0) == 3) return rating;
                    if (any.isEmpty()) any = rating;
                }
                return any;
            }
            return "";
        } catch (org.json.JSONException broken) {
            return "";
        }
    }

    /** The US content rating of a series, such as "TV-MA". */
    static String showCert(String json) {
        if (json == null || json.isEmpty()) return "";
        try {
            JSONArray countries = new JSONObject(json).optJSONArray("results");
            for (int i = 0; countries != null && i < countries.length(); i++) {
                JSONObject country = countries.optJSONObject(i);
                if (country == null || !"US".equals(country.optString("iso_3166_1"))) continue;
                return ProgramRatings.clean(country.optString("rating"));
            }
            return "";
        } catch (org.json.JSONException broken) {
            return "";
        }
    }

    /** 8.437 as "8.4"; a whole number keeps one decimal so the badge does not jitter. */
    static String format(double average) {
        if (average <= 0) return "";
        return String.format(Locale.US, "%.1f", average);
    }

    /** Drops the kept answers, for the tests and for a change of key. */
    void clearMemory() {
        memory.clear();
        certs.clear();
        looked.clear();
        new HashSet<>(bound.keySet()).forEach(bound::remove);
        prefs.edit().clear().apply();
    }
}
