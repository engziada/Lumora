package com.firestick.aura.launcher.ui;

import org.junit.Test;
import static org.junit.Assert.*;

public class KeyboardModelTest {
    @Test public void theGridHasTheLettersDigitsAndPunctuationTheFieldsNeed() {
        StringBuilder all = new StringBuilder();
        for (String[] row : KeyboardModel.ROWS) for (String key : row) all.append(key);
        String keys = all.toString();
        for (char c = 'a'; c <= 'z'; c++) assertTrue("missing " + c, keys.indexOf(c) >= 0);
        for (char c = '0'; c <= '9'; c++) assertTrue("missing " + c, keys.indexOf(c) >= 0);
        for (char c : new char[]{'-', '_', '.', ':', '/', '@'}) assertTrue("missing " + c, keys.indexOf(c) >= 0);
        assertEquals(KeyboardModel.SPACE, KeyboardModel.ROWS[KeyboardModel.ROWS.length - 1][0]);
        assertEquals(KeyboardModel.DONE, KeyboardModel.ROWS[KeyboardModel.ROWS.length - 1][3]);
    }

    @Test public void theHighlightStopsAtTheEdgesOfTheGridAndOfItsRow() {
        KeyboardModel model = new KeyboardModel("");
        model.move(-1, 0);
        assertEquals(0, model.row());
        assertEquals(0, model.column());
        model.move(0, -5);
        assertEquals(0, model.column());
        model.move(1, 0);
        assertEquals("a", model.key());
        model.move(0, 20);
        assertEquals("l", model.key());
        model.move(0, 1);
        assertEquals("l", model.key());
        // The last row is shorter than the one above it: the column comes back inside it.
        model.move(10, 0);
        assertEquals(KeyboardModel.DONE, model.key());
        model.move(0, -3);
        assertEquals(KeyboardModel.SPACE, model.key());
        model.move(-1, 0);
        assertEquals("-", model.key());
    }

    @Test public void typingAppendsAndCapitalisesTheStartOfAField() {
        assertEquals("H", KeyboardModel.type("", "h"));
        assertEquals("Hello", KeyboardModel.type("Hell", "o"));
        // A space starts a new word, so the next letter is a capital, as on a phone keyboard.
        assertEquals("a B", KeyboardModel.type("a ", "b"));
        assertEquals("ab", KeyboardModel.type("a", "b"));
        assertEquals("X", KeyboardModel.type("", "x"));
    }

    @Test public void commandsEditTheText() {
        assertEquals("ab ", KeyboardModel.type("ab", KeyboardModel.SPACE));
        assertEquals("a", KeyboardModel.type("ab", KeyboardModel.DEL));
        assertEquals("", KeyboardModel.type("", KeyboardModel.DEL));
        assertEquals("", KeyboardModel.type("abc", KeyboardModel.CLEAR));
        assertEquals("abc", KeyboardModel.type("abc", KeyboardModel.DONE));
    }

    @Test public void pressTypesTheHighlightedKey() {
        KeyboardModel model = new KeyboardModel("x");
        model.move(0, 20);
        assertEquals("p", model.key());
        assertFalse(model.isCommand());
        model.press();
        assertEquals("xp", model.text());
        model.move(10, 0);
        model.move(0, -3);
        assertEquals(KeyboardModel.SPACE, model.key());
        assertTrue(model.isCommand());
        model.press();
        assertEquals("xp ", model.text());
    }
}
