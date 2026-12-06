package com.firestick.aura.launcher.ui;

import java.util.Locale;

/**
 * The on-screen keyboard's grid and its typing rules, apart from any view, so JUnit covers them
 * without a device. Letters, digits and the punctuation the app's own fields need; the last row
 * holds the commands. The D-pad moves one cell at a time and stops at the edges of each row.
 */
public final class KeyboardModel {
    public static final String SPACE = "SPACE", DEL = "DEL", CLEAR = "CLEAR", DONE = "DONE";

    public static final String[][] ROWS = {
            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l"},
            {"z", "x", "c", "v", "b", "n", "m"},
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"-", "_", ".", ":", "/", "@", "?", "&", "=", "+"},
            {SPACE, DEL, CLEAR, DONE},
    };

    private int row, column;
    private String text;

    public KeyboardModel(String start) {
        this.text = start == null ? "" : start;
    }

    public String text() {
        return text;
    }

    public void setText(String value) {
        text = value == null ? "" : value;
    }

    public int row() {
        return row;
    }

    public int column() {
        return column;
    }

    /** The label under the highlight. */
    public String key() {
        return ROWS[row][column];
    }

    /** Moves the highlight; it stops at the edges of the grid and of its row. */
    public void move(int down, int right) {
        row = Math.max(0, Math.min(ROWS.length - 1, row + down));
        column = Math.max(0, Math.min(ROWS[row].length - 1, column + right));
    }

    /** True when the highlighted key is a command rather than a character. */
    public boolean isCommand() {
        String key = key();
        return SPACE.equals(key) || DEL.equals(key) || CLEAR.equals(key) || DONE.equals(key);
    }

    /** Types the highlighted key into the text. {@code DONE} changes nothing; the caller closes. */
    public void press() {
        text = type(text, key());
    }

    /** The text after one key, so the rule can be tested on its own. */
    public static String type(String text, String key) {
        String current = text == null ? "" : text;
        if (SPACE.equals(key)) return current + " ";
        if (DEL.equals(key)) return current.isEmpty() ? current : current.substring(0, current.length() - 1);
        if (CLEAR.equals(key)) return "";
        if (DONE.equals(key)) return current;
        if (key.length() != 1) return current;
        // A capital at the start of a field or after a space, as a phone keyboard does: these
        // fields hold names, addresses and search terms.
        char letter = key.charAt(0);
        boolean atStart = current.isEmpty() || current.endsWith(" ");
        return current + (atStart ? String.valueOf(letter).toUpperCase(Locale.ROOT) : key);
    }
}
