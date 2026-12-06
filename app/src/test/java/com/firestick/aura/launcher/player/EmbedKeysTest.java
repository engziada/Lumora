package com.firestick.aura.launcher.player;

import android.view.KeyEvent;
import org.junit.Test;
import static org.junit.Assert.*;

public class EmbedKeysTest {
    @Test public void onThePageTheArrowsDriveTheVideo() {
        assertEquals(EmbedKeys.Action.SEEK_BACK, EmbedKeys.route(KeyEvent.KEYCODE_DPAD_LEFT, false));
        assertEquals(EmbedKeys.Action.SEEK_FORWARD, EmbedKeys.route(KeyEvent.KEYCODE_DPAD_RIGHT, false));
        assertEquals(EmbedKeys.Action.TOGGLE_PLAY, EmbedKeys.route(KeyEvent.KEYCODE_DPAD_CENTER, false));
        assertEquals(EmbedKeys.Action.TOGGLE_PLAY, EmbedKeys.route(KeyEvent.KEYCODE_ENTER, false));
        assertEquals(EmbedKeys.Action.OPEN_BAR, EmbedKeys.route(KeyEvent.KEYCODE_DPAD_UP, false));
        assertEquals(EmbedKeys.Action.PAGE_DOWN, EmbedKeys.route(KeyEvent.KEYCODE_DPAD_DOWN, false));
    }

    @Test public void withTheBarOpenTheArrowsBelongToTheButtons() {
        for (int code : new int[]{KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER}) {
            assertEquals("key " + code, EmbedKeys.Action.PASS, EmbedKeys.route(code, true));
        }
    }

    @Test public void backClosesTheBarBeforeItLeavesTheFilm() {
        assertEquals(EmbedKeys.Action.CLOSE_BAR, EmbedKeys.route(KeyEvent.KEYCODE_BACK, true));
        assertEquals(EmbedKeys.Action.PASS, EmbedKeys.route(KeyEvent.KEYCODE_BACK, false));
    }

    @Test public void theScriptsReachTheFirstVideoAndGiveUpQuietly() {
        String seek = EmbedKeys.seekScript(-EmbedKeys.STEP_MS);
        assertTrue(seek.contains("querySelector('video')"));
        assertTrue(seek.contains("-10"));
        assertTrue(seek.contains("return 'none'"));
        assertTrue(EmbedKeys.seekScript(EmbedKeys.STEP_MS).contains("+(10)"));
        assertTrue(EmbedKeys.toggleScript().contains("v.play()"));
        assertTrue(EmbedKeys.toggleScript().contains("v.pause()"));
        assertTrue(EmbedKeys.stateScript().contains("paused"));
    }

    @Test public void playTurnsTheSoundOnBeforeItStartsTheVideo() {
        String toggle = EmbedKeys.toggleScript();
        assertTrue(toggle.contains("v.muted=false"));
        assertTrue(toggle.contains("v.volume=1"));
        assertTrue(toggle.indexOf("v.muted=false") < toggle.indexOf("v.play()"));
        assertTrue(toggle.indexOf("v.volume=1") < toggle.indexOf("v.play()"));
    }
}
