package de.xmassmp.totem;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CountdownTest {

    @Test
    void countsEveryNumberOnceAndFillsTheWholeTime() {
        Countdown countdown = new Countdown(10, 400);
        int last = 11;
        int[] shown = new int[11];
        for (int t = 0; t < 400; t++) {
            int n = countdown.number(t);
            assertTrue(n == last || n == last - 1, "Sprung von " + last + " auf " + n);
            shown[n]++;
            last = n;
        }
        assertEquals(1, last);
        assertEquals(0, countdown.number(400));
        assertTrue(shown[1] > shown[2] && shown[2] > shown[3] && shown[3] > shown[4], "das Finale dehnt sich");
        assertTrue(shown[10] >= 20, "auch die ersten Zahlen stehen mindestens eine Sekunde");
    }

    @Test
    void worksForTinyTotals() {
        Countdown countdown = new Countdown(1, 1);
        assertEquals(1, countdown.number(0));
        assertEquals(0, countdown.number(1));
    }
}
