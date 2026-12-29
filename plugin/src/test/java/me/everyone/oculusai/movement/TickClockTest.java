package me.everyone.oculusai.movement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TickClockTest {
    private static final long MS = 1_000_000L;

    /** Runs ticks of the given length and tells whether any came ahead of real time. */
    private static boolean ahead(TickClock clock, long from, int ticks, long length, long ping) {
        boolean any = false;
        for (int i = 0; i < ticks; i++) {
            long now = from + i * length * MS;
            any |= clock.tick(now, now - ping * MS) > 0L;
        }
        return any;
    }

    @Test void normalSpeedIsFineAtAnyPing() {
        assertFalse(ahead(new TickClock(), 0L, 5000, 50, 0));
        assertFalse(ahead(new TickClock(), 0L, 5000, 50, 300));
    }

    @Test void fasterClientIsNoticed() {
        assertTrue(ahead(new TickClock(), 0L, 400, 45, 100));
    }

    @Test void catchingUpAfterAFreezeIsFine() {
        TickClock clock = new TickClock();
        assertFalse(ahead(clock, 0L, 100, 50, 50));
        assertFalse(ahead(clock, 100 * 50 * MS + 3000 * MS, 10, 0, 50));
    }
}
