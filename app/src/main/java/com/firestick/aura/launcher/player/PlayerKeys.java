package com.firestick.aura.launcher.player;

import android.view.KeyEvent;

/**
 * One key scheme for every player, so the remote behaves the same wherever a film or a channel is
 * playing. Left and Right always seek, whether the controls are up or not; Up and Down belong to
 * the controls once they are showing, and while they are hidden they open them (a film) or change
 * channel (live TV); OK pauses a film while the controls are hidden and activates the focused
 * control once they are up. Pure logic, so JUnit covers it without a device.
 */
public final class PlayerKeys {
    /** One press, and one held past five repeats. */
    public static final long STEP_MS = 10_000L, LONG_STEP_MS = 30_000L;

    public enum Action {
        SEEK_BACK, SEEK_FORWARD, SHOW_CONTROLS, CHANNEL_UP, CHANNEL_DOWN, TOGGLE_PLAY, SUBTITLE, PASS
    }

    private PlayerKeys() { }

    /**
     * What the remote should do now. {@code live} is a channel player rather than a film: its Up
     * and Down change channel while the controls are hidden, and it has no subtitle style.
     */
    public static Action route(int code, boolean controlsShowing, boolean live) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                return Action.SEEK_BACK;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                return Action.SEEK_FORWARD;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (controlsShowing) return Action.PASS;
                return live ? Action.CHANNEL_UP : Action.SHOW_CONTROLS;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (controlsShowing) return Action.PASS;
                return live ? Action.CHANNEL_DOWN : Action.SHOW_CONTROLS;
            case KeyEvent.KEYCODE_CHANNEL_UP:
                return live ? Action.CHANNEL_UP : Action.PASS;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                return live ? Action.CHANNEL_DOWN : Action.PASS;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // A film pauses while the controls are hidden; with them up, OK belongs to the
                // focused control. Live TV keeps its own OK behaviour untouched.
                return !live && !controlsShowing ? Action.TOGGLE_PLAY : Action.PASS;
            case KeyEvent.KEYCODE_MENU:
                return live ? Action.PASS : Action.SUBTITLE;
            default:
                return Action.PASS;
        }
    }

    /** How far one press seeks: a longer step while the key is held. */
    public static long step(boolean held) {
        return held ? LONG_STEP_MS : STEP_MS;
    }
}
