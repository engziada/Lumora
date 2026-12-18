package com.firestick.aura.launcher.model;

/**
 * A film for the Movies tab: a free Pluto TV On Demand title, or, where Pluto TV is not
 * available, a feature film from the Internet Archive that its uploader marked public domain.
 */
public final class Movie {
    public static final String ARCHIVE = "archive";
    public static final String PLUTO = "pluto";
    /** Sources of the 18+ shelf: the Eporner API, and a Jellyfin or Stash server the user runs. */
    public static final String EPORNER = "eporner", JELLYFIN = "jellyfin", STASH = "stash";

    public final String source, id, title, year, description;
    /** Running time in minutes; 0 when the source gives none. */
    public final int minutes;
    /** Shown only after the lock key, like the IPTV Adults category. */
    public final boolean mature;
    /** Content rating such as PG-13 or TV-MA, genre, and a 16:9 still; empty when unknown. */
    public final String rating, genre, image;

    public Movie(String id, String title, String year, int minutes, String description, boolean mature) {
        this(ARCHIVE, id, title, year, minutes, description, mature, "", "", "");
    }

    public Movie(String source, String id, String title, String year, int minutes, String description,
                 boolean mature, String rating, String genre, String image) {
        this.source = PLUTO.equals(source) || EPORNER.equals(source) || JELLYFIN.equals(source)
                || STASH.equals(source) ? source : ARCHIVE;
        this.id = id;
        this.title = title;
        this.year = year;
        this.minutes = minutes;
        this.description = description;
        this.mature = mature;
        this.rating = rating == null ? "" : rating;
        this.genre = genre == null ? "" : genre;
        this.image = image == null ? "" : image;
    }

    /** Plays in a web page (the source's own embed) because it gives no direct video file. */
    public boolean isEmbed() {
        return EPORNER.equals(source);
    }

    /** Provider IDs are local to their catalogue. */
    public String key() { return source + ":" + id; }

    public boolean isPluto() {
        return PLUTO.equals(source);
    }

    /** The source's still: Pluto's 16:9 key art, or the archive's item tile of about 180 px. */
    public String thumbnail() {
        return image.isEmpty() ? "https://archive.org/services/img/" + id : image;
    }
}
