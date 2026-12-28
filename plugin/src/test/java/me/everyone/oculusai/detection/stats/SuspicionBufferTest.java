package me.everyone.oculusai.detection.stats;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

@DisplayName("suspicion buffer arithmetic")
class SuspicionBufferTest {
    @Test void sustainedCleanCombatReleasesFullProductionBuffer() {
        double buffer = 20.0D;
        for (int i = 0; i < 10; i++) {
            double previous = buffer;
            buffer = SuspicionBuffer.add(buffer, .1D, .5D, 8D, 1.5D, .4D, 20D, 0D);
            org.junit.jupiter.api.Assertions.assertTrue(buffer <= previous);
        }
        assertEquals(0D, buffer, 1e-12D);
    }

    private static final double SUSPICION = 0.5D;
    private static final double GAIN = 1.5D;
    private static final double DECAY = 1.4D;
    private static final double LEAK = 0.4D;
    private static final double MAX = 10.0D;
    private static final double NO_CAP = 0.0D;

    private static double add(double buffer, double probability) {
        return SuspicionBuffer.add(buffer, probability, SUSPICION, GAIN, DECAY, LEAK, MAX, NO_CAP);
    }

    @Test
    @DisplayName("a burst of cheating builds the buffer exactly as before")
    void growthIsUnchanged() {
        double buffer = 0.0D;
        for (int i = 0; i < 4; i++) {
            buffer = add(buffer, 0.90D);
        }
        assertEquals(2.4D, buffer, 1.0E-12D);
    }

    @Test
    @DisplayName("one honest window clears a two-second cheat burst")
    void shortBurstDoesNotOutliveTheCheat() {
        double buffer = 0.0D;
        for (int i = 0; i < 4; i++) {
            buffer = add(buffer, 0.90D);
        }
        assertEquals(2.4D, buffer, 1.0E-12D);
        buffer = add(buffer, 0.10D);
        assertEquals(1.104D, buffer, 1.0E-12D);
    }

    @Test
    @DisplayName("a reading on the suspicion line still releases the buffer")
    void lineItselfLeaks() {
        assertEquals(1.5D, add(2.5D, SUSPICION), 1.0E-12D);
    }

    @Test
    @DisplayName("a zero leak reproduces the old arithmetic")
    void leakCanBeDisabled() {
        double withOldRule = Math.max(0.0D, Math.min(MAX,
                2.5D + (0.10D - SUSPICION) * DECAY));
        assertEquals(withOldRule, SuspicionBuffer.add(2.5D, 0.10D, SUSPICION,
                GAIN, DECAY, 0.0D, MAX, NO_CAP), 1.0E-12D);
    }

    @Test
    @DisplayName("the cap limits one reading without touching the rest")
    void capLimitsASingleReading() {
        assertEquals(0.735D,
                SuspicionBuffer.add(0.0D, 0.99D, SUSPICION, GAIN, DECAY, LEAK, MAX, NO_CAP),
                1.0E-12D);
        assertEquals(0.4D,
                SuspicionBuffer.add(0.0D, 0.99D, SUSPICION, GAIN, DECAY, LEAK, MAX, 0.4D),
                1.0E-12D);
        assertEquals(0.15D,
                SuspicionBuffer.add(0.0D, 0.60D, SUSPICION, GAIN, DECAY, LEAK, MAX, 0.4D),
                1.0E-12D);
    }

    @Test
    @DisplayName("the cap does not interfere with release")
    void capLeavesDecayAlone() {
        assertEquals(add(2.5D, 0.10D),
                SuspicionBuffer.add(2.5D, 0.10D, SUSPICION, GAIN, DECAY, LEAK, MAX, 0.4D),
                1.0E-12D);
    }

    @Test
    @DisplayName("live settings need ten certain windows to punish")
    void liveSettingsNeedSustainedEvidence() {
        double buffer = 0.0D;
        int windows = 0;
        while (buffer < 15.0D) {
            buffer = SuspicionBuffer.add(SuspicionBuffer.CUSUM, buffer, 0.99D, 0.8D, 8D, 3D, .4D, 20D, 1.5D);
            windows++;
        }
        assertEquals(10, windows);
        assertEquals(0.0D, SuspicionBuffer.add(SuspicionBuffer.CUSUM, 0D, 0.8D, 0.8D, 8D, 3D, .4D, 20D, 1.5D), 1e-12D);
    }

    @Test
    @DisplayName("the buffer stays inside its bounds")
    void clamped() {
        assertEquals(MAX, add(MAX, 0.99D), 1.0E-12D);
        assertEquals(0.0D, add(0.0D, 0.01D), 1.0E-12D);
    }
}
