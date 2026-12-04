package com.firestick.aura.launcher.manager;

import com.firestick.aura.launcher.model.Movie;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class MovieSourcesTest {
    @Test public void epornerAnswerBecomesMatureFilms() {
        String json = "{\"videos\":[{\"id\":\"qRUozaAEOGb\",\"title\":\"A &amp; B\",\"keywords\":\"vintage, hd, ab, retro\","
                + "\"length_sec\":5399,\"default_thumb\":{\"src\":\"https://static.example/t.jpg\"}},"
                + "{\"id\":\"../bad\",\"title\":\"Bad id\"},{\"id\":\"x1\",\"title\":\"\"}]}";
        List<Movie> movies = MovieSources.parseEporner(json);
        assertEquals(1, movies.size());
        Movie film = movies.get(0);
        assertEquals(Movie.EPORNER, film.source);
        assertTrue(film.mature);
        assertTrue(film.isEmbed());
        assertEquals(89, film.minutes);
        assertEquals("vintage · retro", film.genre);
        assertEquals("https://static.example/t.jpg", film.image);
        assertTrue(MovieSources.parseEporner("not json").isEmpty());
    }

    @Test public void epornerUrlIsEncodedAndAsksForHighQuality() {
        String url = MovieSources.epornerUrl("", "top-weekly", 60);
        assertTrue(url.startsWith("https://www.eporner.com/api/v2/video/search/?query=all"));
        assertTrue(url.contains("order=top-weekly") && url.contains("lq=0") && url.contains("per_page=60"));
        assertTrue(MovieSources.epornerUrl("a b&c", "top-rated", 5).contains("query=a+b%26c"));
        assertEquals("https://www.eporner.com/embed/abc/", MovieSources.epornerEmbed("abc"));
    }

    @Test public void jellyfinItemsBecomeFilms() {
        String json = "{\"Items\":[{\"Id\":\"0123456789abcdef0123456789abcdef\",\"Name\":\"Home film\",\"ProductionYear\":1975,"
                + "\"RunTimeTicks\":54000000000,\"Overview\":\"<p>Plot</p>\",\"Genres\":[\"Drama\"],\"ImageTags\":{\"Primary\":\"t\"}},"
                + "{\"Id\":\"bad id\",\"Name\":\"x\"}]}";
        List<Movie> movies = MovieSources.parseJellyfin(json, "https://media.example");
        assertEquals(1, movies.size());
        assertEquals(90, movies.get(0).minutes);
        assertEquals("1975", movies.get(0).year);
        assertEquals("Plot", movies.get(0).description);
        assertEquals("https://media.example/Items/0123456789abcdef0123456789abcdef/Images/Primary?maxWidth=480",
                movies.get(0).image);
        assertEquals("http://h:8096/Videos/abc/stream?static=true&api_key=k%2F1", MovieSources.jellyfinStream("http://h:8096", "abc", "k/1"));
    }

    @Test public void stashScenesBecomeFilms() {
        String json = "{\"data\":{\"findScenes\":{\"scenes\":[{\"id\":\"42\",\"title\":\"Scene\",\"date\":\"2019-05-01\","
                + "\"details\":\"d\",\"files\":[{\"duration\":1800.5}]},{\"id\":\"x\",\"title\":\"bad\"}]}}}";
        List<Movie> movies = MovieSources.parseStash(json);
        assertEquals(1, movies.size());
        assertEquals(30, movies.get(0).minutes);
        assertEquals("2019", movies.get(0).year);
        assertEquals("http://h:9999/scene/42/stream?apikey=k", MovieSources.stashStream("http://h:9999", "42", "k"));
        assertEquals("http://h:9999/scene/42/stream", MovieSources.stashStream("http://h:9999", "42", ""));
    }

    @Test public void serverAddressIsTheBareAddress() {
        assertTrue(MovieSources.validServer("http://192.168.1.20:8096"));
        assertTrue(MovieSources.validServer("https://media.example"));
        assertFalse(MovieSources.validServer("ftp://media.example"));
        assertFalse(MovieSources.validServer("http://user:pw@media.example"));
        assertFalse(MovieSources.validServer("http://media.example/?x=1"));
        assertFalse(MovieSources.validServer("not a url"));
        assertEquals("http://h:1", MovieSources.cleanBase(" http://h:1// "));
    }

    @Test public void pornDbGivesTheFirstDescription() {
        assertEquals("A scene", MovieSources.parsePornDb("{\"data\":[{\"description\":\"<b>A scene</b>\"}]}"));
        assertEquals("", MovieSources.parsePornDb("{\"data\":[]}"));
        assertEquals("", MovieSources.parsePornDb("garbage"));
    }

    @Test public void mixDealsOneFilmFromEachSourceInTurnWithoutRepeats() {
        Movie a1 = new Movie(Movie.EPORNER, "a1", "A1", "", 1, "", true, "", "", "");
        Movie a2 = new Movie(Movie.EPORNER, "a2", "A2", "", 1, "", true, "", "", "");
        Movie b1 = new Movie("b1", "B1", "1950", 1, "", true);
        Movie b2 = new Movie("b2", "B2", "1950", 1, "", true);
        List<Movie> mixed = MovieLibrary.interleave(Arrays.asList(Arrays.asList(a1, a2), Arrays.asList(b1, b2, b1),
                Collections.<Movie>emptyList()), 10);
        assertEquals(Arrays.asList(a1, b1, a2, b2), mixed);
        assertEquals(2, MovieLibrary.interleave(Arrays.asList(Arrays.asList(a1, a2), Arrays.asList(b1, b2)), 2).size());
    }

    @Test public void embedHostIsLimitedToTheSourceItself() {
        assertTrue(MovieSources.embedHostAllowed("https://www.eporner.com/embed/abc/"));
        assertFalse(MovieSources.embedHostAllowed("https://eporner.com.evil.example/x"));
        assertFalse(MovieSources.embedHostAllowed("http://evil.example/"));
    }
}
