package me.everyone.oculusai.check.engine;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MovementTimerTest {
    @Test
    void longStallsCannotAccumulateUnlimitedCredit() {
        var timer = new MovementTimer();
        timer.record(0, false);
        assertEquals(-4950, timer.record(60_000_000_000L, false));
        assertEquals(-4900, timer.record(60_000_000_000L, false));
        assertEquals(-1000, timer.record(60_000_000_000L, true));
    }

    @Test
    void restartDiscardsPreviousArrivalTime() {
        var timer = new MovementTimer();
        timer.record(1, false);
        timer.restart();
        assertEquals(-1000, timer.record(5_000_000_000L, false));
        assertEquals(-950, timer.record(5_000_000_000L, false));
    }
}
