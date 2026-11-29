package com.firestick.aura.launcher.manager;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The parts of {@link TmdbScores} that decide what the badge says, without a device or a network. */
public class TmdbScoresTest {
    @Test
    public void titlesMatchAcrossYearsPunctuationAndCase() {
        assertEquals("the matrix", TmdbScores.key("The Matrix (1999)"));
        assertEquals("the matrix", TmdbScores.key("the matrix"));
        assertEquals("mission impossible fallout", TmdbScores.key("Mission: Impossible – Fallout 2018"));
        assertEquals("", TmdbScores.key(null));
        assertEquals("", TmdbScores.key("  "));
    }

    @Test
    public void theExactTitleWinsOverAHigherRatedLookalike() {
        String json = "{\"results\":["
                + "{\"title\":\"The Matrix Reloaded\",\"vote_average\":7.3,\"vote_count\":9000},"
                + "{\"title\":\"The Matrix\",\"vote_average\":8.2,\"vote_count\":24000}]}";
        assertEquals("8.2", TmdbScores.best(json, "The Matrix (1999)"));
    }

    @Test
    public void aThinlyVotedResultIsIgnored() {
        String json = "{\"results\":[{\"title\":\"Some Film\",\"vote_average\":9.9,\"vote_count\":3}]}";
        assertEquals("", TmdbScores.best(json, "Some Film"));
    }

    @Test
    public void aLookalikeIsBetterThanNothingWhenNothingMatches() {
        String json = "{\"results\":[{\"title\":\"Another Title\",\"vote_average\":6.44,\"vote_count\":400}]}";
        assertEquals("6.4", TmdbScores.best(json, "A Missing Title"));
    }

    @Test
    public void brokenOrEmptyAnswersGiveNoScore() {
        assertEquals("", TmdbScores.best("", "The Matrix"));
        assertEquals("", TmdbScores.best("{\"results\":[]}", "The Matrix"));
        assertEquals("", TmdbScores.best("not json", "The Matrix"));
    }

    @Test
    public void scoresKeepOneDecimal() {
        assertEquals("8.4", TmdbScores.format(8.437));
        assertEquals("9.0", TmdbScores.format(9));
        assertEquals("", TmdbScores.format(0));
    }

    @Test
    public void aKeptAnswerExpiresSoonerWhenNothingWasFound() {
        long now = 10_000_000_000L;
        assertTrue(TmdbScores.fresh("8.4", now - TmdbScores.HIT_MS + 1000L, now));
        assertFalse(TmdbScores.fresh("8.4", now - TmdbScores.HIT_MS - 1000L, now));
        assertTrue(TmdbScores.fresh("", now - TmdbScores.MISS_MS + 1000L, now));
        assertFalse(TmdbScores.fresh("", now - TmdbScores.MISS_MS - 1000L, now));
        // A clock that moved backwards does not throw the answer away.
        assertTrue(TmdbScores.fresh("8.4", now + 60_000L, now));
    }

    @Test
    public void aFilmGetsItsUsTheatricalCertification() {
        String json = "{\"results\":[{\"iso_3166_1\":\"GB\",\"release_dates\":[{\"certification\":\"15\",\"type\":3}]},"
                + "{\"iso_3166_1\":\"US\",\"release_dates\":[{\"certification\":\"\",\"type\":1},"
                + "{\"certification\":\"R\",\"type\":5},{\"certification\":\"PG-13\",\"type\":3}]}]}";
        assertEquals("PG-13", TmdbScores.filmCert(json));
    }

    @Test
    public void aFilmWithoutATheatricalDateUsesAnyUsCertification() {
        String json = "{\"results\":[{\"iso_3166_1\":\"US\",\"release_dates\":[{\"certification\":\"nc-17\",\"type\":4}]}]}";
        assertEquals("NC-17", TmdbScores.filmCert(json));
    }

    @Test
    public void aSeriesGetsItsUsContentRating() {
        String json = "{\"results\":[{\"iso_3166_1\":\"DE\",\"rating\":\"16\"},{\"iso_3166_1\":\"US\",\"rating\":\"TV-MA\"}]}";
        assertEquals("TV-MA", TmdbScores.showCert(json));
    }

    @Test
    public void noUsRatingOrABrokenAnswerGivesNone() {
        assertEquals("", TmdbScores.filmCert("{\"results\":[{\"iso_3166_1\":\"FR\",\"release_dates\":[]}]}"));
        assertEquals("", TmdbScores.showCert("{\"results\":[]}"));
        assertEquals("", TmdbScores.filmCert("not json"));
        assertEquals("", TmdbScores.showCert(""));
    }

    @Test
    public void theIdFollowsTheSameChoiceAsTheScore() {
        String json = "{\"results\":[{\"id\":7,\"title\":\"The Matrix Reloaded\",\"vote_average\":9,\"vote_count\":900},"
                + "{\"id\":603,\"title\":\"The Matrix\",\"vote_average\":8.2,\"vote_count\":100}]}";
        assertEquals("603", TmdbScores.idOf(json, "The Matrix (1999)"));
        assertEquals("7", TmdbScores.idOf(json, "Something Else"));
        assertEquals("", TmdbScores.idOf("{\"results\":[]}", "The Matrix"));
    }
}
