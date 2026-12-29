package me.everyone.oculusai.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SilenceTest {

    private static final long MS = 1_000_000L;

    @Test
    void answersWithoutTicksAddUp() {
        Habits habits = new Habits();
        for (int i = 0; i < 6; i++) {
            habits.answer(i * 200 * MS);
        }
        assertEquals(1000 * MS, habits.silentNanos());
        habits.end(new Step(), 0);
        assertEquals(0L, habits.silentNanos());
    }

    @Test
    void aBurstAfterLagIsNoSilence() {
        Habits habits = new Habits();
        for (int i = 0; i < 40; i++) {
            habits.answer(i * MS);
        }
        assertEquals(0L, habits.silentNanos());
    }

    @Test
    void everyVersionSinceTheFirstIsKnown() {
        for (int protocol = 768; protocol <= 777; protocol++) {
            assertNotNull(Physics.forProtocol(protocol));
        }
    }
}
