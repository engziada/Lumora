package com.firestick.aura.launcher.player;

import android.view.KeyEvent;
import org.junit.Test;
import static org.junit.Assert.*;

public class PlayerKeysTest {
    private static final boolean HIDDEN = false, SHOWN = true, FILM = false, LIVE = true;

    @Test public void leftAndRightSeekWhetherTheControlsAreUpOrNot() {
        for (boolean controls : new boolean[]{HIDDEN, SHOWN}) {
            for (boolean live : new boolean[]{FILM, LIVE}) {
                assertEquals(PlayerKeys.Action.SEEK_BACK, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_LEFT, controls, live));
                assertEquals(PlayerKeys.Action.SEEK_FORWARD, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_RIGHT, controls, live));
            }
        }
    }

    @Test public void mediaKeysSeekToo() {
        assertEquals(PlayerKeys.Action.SEEK_BACK, PlayerKeys.route(KeyEvent.KEYCODE_MEDIA_REWIND, HIDDEN, FILM));
        assertEquals(PlayerKeys.Action.SEEK_FORWARD, PlayerKeys.route(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, SHOWN, LIVE));
    }

    @Test public void upAndDownOpenTheControlsOfAFilmAndBelongToThemOnceUp() {
        assertEquals(PlayerKeys.Action.SHOW_CONTROLS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_UP, HIDDEN, FILM));
        assertEquals(PlayerKeys.Action.SHOW_CONTROLS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_DOWN, HIDDEN, FILM));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_UP, SHOWN, FILM));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_DOWN, SHOWN, FILM));
    }

    @Test public void upAndDownChangeChannelOnLiveTvUntilTheControlsAreUp() {
        assertEquals(PlayerKeys.Action.CHANNEL_UP, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_UP, HIDDEN, LIVE));
        assertEquals(PlayerKeys.Action.CHANNEL_DOWN, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_DOWN, HIDDEN, LIVE));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_UP, SHOWN, LIVE));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_DOWN, SHOWN, LIVE));
        assertEquals(PlayerKeys.Action.CHANNEL_UP, PlayerKeys.route(KeyEvent.KEYCODE_CHANNEL_UP, SHOWN, LIVE));
        assertEquals(PlayerKeys.Action.CHANNEL_DOWN, PlayerKeys.route(KeyEvent.KEYCODE_CHANNEL_DOWN, HIDDEN, LIVE));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_CHANNEL_UP, HIDDEN, FILM));
    }

    @Test public void okPausesAFilmWhileHiddenAndIsLeftToTheControlsWhenUp() {
        assertEquals(PlayerKeys.Action.TOGGLE_PLAY, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_CENTER, HIDDEN, FILM));
        assertEquals(PlayerKeys.Action.TOGGLE_PLAY, PlayerKeys.route(KeyEvent.KEYCODE_ENTER, HIDDEN, FILM));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_CENTER, SHOWN, FILM));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_DPAD_CENTER, HIDDEN, LIVE));
    }

    @Test public void menuIsTheSubtitleStyleForFilmsOnly() {
        assertEquals(PlayerKeys.Action.SUBTITLE, PlayerKeys.route(KeyEvent.KEYCODE_MENU, HIDDEN, FILM));
        assertEquals(PlayerKeys.Action.SUBTITLE, PlayerKeys.route(KeyEvent.KEYCODE_MENU, SHOWN, FILM));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_MENU, HIDDEN, LIVE));
    }

    @Test public void everythingElseIsLeftAlone() {
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_BACK, HIDDEN, FILM));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_A, SHOWN, LIVE));
        assertEquals(PlayerKeys.Action.PASS, PlayerKeys.route(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, HIDDEN, FILM));
    }

    @Test public void aHeldKeyTakesTheLongerStep() {
        assertEquals(10_000L, PlayerKeys.step(false));
        assertEquals(30_000L, PlayerKeys.step(true));
        assertTrue(PlayerKeys.LONG_STEP_MS > PlayerKeys.STEP_MS);
    }
}
