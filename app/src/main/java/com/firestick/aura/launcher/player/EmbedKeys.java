package com.firestick.aura.launcher.player;

import android.view.KeyEvent;

/**
 * The remote scheme inside the web player: with the page in focus, Left and Right seek the page's
 * video by ten seconds, OK plays or pauses it, Up opens the button bar and Down scrolls the page.
 * With the bar open, the arrows move between its buttons and Back closes it. Pure logic, unit tested.
 */
public final class EmbedKeys {
    public static final long STEP_MS = 10_000L;

    public enum Action { SEEK_BACK, SEEK_FORWARD, TOGGLE_PLAY, OPEN_BAR, CLOSE_BAR, PAGE_DOWN, PASS }

    private EmbedKeys() { }

    public static Action route(int code, boolean barShowing) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return barShowing ? Action.PASS : Action.SEEK_BACK;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return barShowing ? Action.PASS : Action.SEEK_FORWARD;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return barShowing ? Action.PASS : Action.TOGGLE_PLAY;
            case KeyEvent.KEYCODE_DPAD_UP:
                return barShowing ? Action.PASS : Action.OPEN_BAR;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return barShowing ? Action.PASS : Action.PAGE_DOWN;
            case KeyEvent.KEYCODE_BACK:
                return barShowing ? Action.CLOSE_BAR : Action.PASS;
            default:
                return Action.PASS;
        }
    }

    /** Runs in the page: seeks its first video, and answers "none" when the page has no video to reach. */
    public static String seekScript(long deltaMs) {
        return "(function(){var v=document.querySelector('video');if(!v)return 'none';"
                + "v.currentTime=Math.max(0,(v.currentTime||0)+(" + (deltaMs / 1000L) + "));"
                + "return v.paused?'paused':'playing';})()";
    }

    /**
     * Runs in the page: turns the sound on, then plays a paused video or pauses a playing one. The
     * unmute comes first because a page that starts its player from script comes up muted, and its
     * own volume control is a touch target the remote cannot reach.
     */
    public static String toggleScript() {
        return "(function(){var v=document.querySelector('video');if(!v)return 'none';"
                + "v.muted=false;v.volume=1;"
                + "if(v.paused){v.play();return 'playing';}v.pause();return 'paused';})()";
    }

    /** Runs in the page: what the video is doing, for the status line. */
    public static String stateScript() {
        return "(function(){var v=document.querySelector('video');if(!v)return 'none';"
                + "return v.paused?'paused':'playing';})()";
    }
}
