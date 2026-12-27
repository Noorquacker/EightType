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
                Arc arc = new Arc(left, WIDTH, top, ROW);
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

    @Test
    public void theFarSideHangsDown() {
        Arc arc = new Arc(false, WIDTH, 0, ROW);
        arc.bend(WIDTH, 0);
        assertEquals(WIDTH, arc.x, 0.01f);
        assertEquals(0, arc.y, 0.01f);
        arc.bend(0, 0);
        assertEquals(0, arc.x, 0.01f);
        assertEquals(ROW, arc.y, 0.01f);
        arc.bend(0, 3 * ROW);
        assertEquals(WIDTH / 4, arc.x, 0.01f);
        assertEquals(4 * ROW, arc.y, 0.01f);
        assertEquals(arc.y, arc.edge(arc.x), 0.01f);
    }

    @Test
    public void oneHandIsTheMirrorOfTheOther() {
        Arc right = new Arc(false, WIDTH, 0, ROW), left = new Arc(true, WIDTH, 0, ROW);
        right.bend(200, 300);
        left.bend(WIDTH - 200, 300);
        assertEquals(WIDTH - right.x, left.x, 0.01f);
        assertEquals(right.y, left.y, 0.01f);
        assertEquals(right.edge(300), left.edge(WIDTH - 300), 0.01f);
    }

    @Test
    public void touchesOutsideStayFinite() {
        Arc arc = new Arc(false, WIDTH, 0, ROW);
        for (float x : new float[] {-5000, 5000}) {
            for (float y : new float[] {-5000, 5000}) {
                arc.straighten(x, y);
                assertTrue(Math.abs(arc.x) < 20000 && Math.abs(arc.y) < 20000);
            }
        }
    }
}
