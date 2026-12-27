package com.nqind.noortype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.nqind.noortype.Theme.Kind;
import com.nqind.noortype.Theme.Part;
import java.util.HashSet;
import java.util.Set;
import org.junit.Test;

public final class ThemeTest {
    private static void assertSame(Theme expected, Theme actual) {
        assertEquals(expected.name, actual.name);
        for (Part p : Part.values()) assertEquals(p.key, expected.get(p), actual.get(p));
    }

    @Test
    public void everythingComesBackFromText() {
        Theme theme = new Theme("Night: \u201cred\u201d \ud83d\udc08\u200d\u2b1b");
        int i = 0;
        for (Part p : Part.values()) {
            ++i;
            theme.set(p, p.isColor() ? 0x01020304 * i : p.kind == Kind.SWITCH ? 1 - theme.get(p) : p.least + i * p.step);
        }
        assertSame(theme, Theme.read(theme.write()));
        assertSame(theme, Theme.read("Look at this!\r\n\r\n" + theme.write().replace("\n", "\r\n") + "\r\nSent from my phone"));
    }

    @Test
    public void whatIsMissingOrWrongStaysAsUsual() {
        Theme usual = new Theme("x");
        assertSame(usual, Theme.read("NoorType theme\nname: x"));
        assertSame(usual, Theme.read("NoorType theme\nname: x\nletters: red\nkey: #12345\ngap: wide\nwings: #ffffff\ncorner\n: :\n"));
        assertNull(Theme.read("name: x\nletters: #ffffff"));
        assertNull(Theme.read(""));
    }

    @Test
    public void valuesStayInRange() {
        Theme theme = Theme.read("NoorType theme\nname: x\ncorner: 1e30\ngap: -5\nshine: NaN\nbackground: #00112233\nkey: #80112233\nletters: aabbcc");
        assertEquals(Part.CORNER.most, theme.get(Part.CORNER));
        assertEquals(0, theme.get(Part.GAP));
        assertTrue(theme.get(Part.SHINE) >= 0 && theme.get(Part.SHINE) <= Part.SHINE.most);
        assertEquals(0xff112233, theme.get(Part.BACKGROUND));  // or the app behind would be seen
        assertEquals(0x80112233, theme.get(Part.KEY));
        assertEquals(0xffaabbcc, theme.get(Part.LETTERS));
    }

    @Test
    public void namesFitInALine() {
        assertEquals("a b", new Theme(" a\n\tb ").name);
        String cats = "\ud83d\udc08".repeat(30);
        assertEquals(cats.substring(0, 40), new Theme(cats).name);
        assertEquals("a" + cats.substring(0, 38), new Theme("a" + cats).name);  // no half of one
    }

    @Test
    public void partsHaveKeysOfTheirOwn() {
        Set<String> keys = new HashSet<>();
        for (Part p : Part.values()) assertTrue(p.key, keys.add(p.key) && !p.key.equals("name") && !p.key.contains(":"));
        assertNotEquals(0, keys.size());
    }
}
