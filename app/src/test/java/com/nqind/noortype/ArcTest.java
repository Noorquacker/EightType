package com.nqind.noortype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public final class ArcTest {
    private static final float WIDTH = 864, ROW = 184;

    @Test
    public void touchesComeBackToTheirKeys() {
        for (boolean left : new boolean[] {false, true}) {
            for (float top : new float[] {0, ROW}) {
                Arc arc = new Arc(left, WIDTH, top, ROW, 1);
                for (float x = 0; x <= WIDTH; x += 36) {
                    for (float y = -ROW; y <= top + 3.5f * ROW; y += 23) {
                        arc.bend(x, y);
                        arc.straighten(arc.x, arc.y);
                        assertEquals(x, arc.x, 0.1f);
                        assertEquals(y, arc.y, 0.1f);
                    }
                }
            }
        }
    }

    /** The middles of keys, measured in Nintype 1: across and down, in keys and rows */
    @Test
    public void keysAreWhereNintypeHasThem() {
        Arc arc = new Arc(false, 10, 0, 1, 1);
        float[][] keys = {{0.5f, 0.5f, 0.96f, 1.36f}, {9.5f, 0.5f, 9.52f, 0.5f}, {0.89f, 1.5f, 1.69f, 2.38f}, {8.89f, 1.5f, 8.99f, 1.5f}, {2, 2.5f, 3.26f, 3.18f}, {8, 2.5f, 8.32f, 2.5f}};
        for (float[] k : keys) {
            arc.bend(k[0], k[1]);
            assertEquals(k[2], arc.x, 0.08f);
            assertEquals(k[3], arc.y, 0.1f);
        }
    }

    @Test
    public void theThirdNextToTheThumbIsHardlyLower() {
        Arc arc = new Arc(false, WIDTH, 0, ROW, 1);
        arc.bend(WIDTH * 2 / 3, 0);
        assertEquals(0, arc.y, ROW * 0.1f);
        arc.bend(0, 0);
        assertEquals(ROW, arc.y, 0.01f);
    }

    @Test
    public void whatIsBelowBeginsWhereTheLettersEnd() {
        Arc arc = new Arc(false, WIDTH, 0, ROW, 1);
        for (float x = 0; x <= WIDTH; x += 50) {
            arc.bend(x, 3 * ROW, 2.5f * ROW);
            assertEquals(arc.y, arc.edge(arc.x), 0.01f);
        }
    }

    @Test
    public void oneHandIsTheMirrorOfTheOther() {
        Arc right = new Arc(false, WIDTH, 0, ROW, 1), left = new Arc(true, WIDTH, 0, ROW, 1);
        right.bend(200, 300);
        left.bend(WIDTH - 200, 300);
        assertEquals(WIDTH - right.x, left.x, 0.01f);
        assertEquals(right.y, left.y, 0.01f);
        assertEquals(right.edge(300), left.edge(WIDTH - 300), 0.01f);
    }

    @Test
    public void touchesOutsideStayFinite() {
        Arc arc = new Arc(false, WIDTH, 0, ROW, 1);
        for (float x : new float[] {-5000, 5000}) {
            for (float y : new float[] {-5000, 5000}) {
                arc.straighten(x, y);
                assertTrue(Math.abs(arc.x) < 20000 && Math.abs(arc.y) < 20000);
            }
        }
    }
}
