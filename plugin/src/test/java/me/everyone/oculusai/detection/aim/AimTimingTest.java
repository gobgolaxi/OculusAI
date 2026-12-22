package me.everyone.oculusai.detection.aim;

import me.everyone.oculusai.detection.sample.RotationSample;
import me.everyone.oculusai.detection.sample.RotationWindowCodec;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AimTimingTest {
    @Test
    void steadyMovementAndSmallJitterStayEligible() {
        assertFalse(AimTiming.unstable(window(50, 45, 59, 52, 48, 43)));
        assertFalse(AimTiming.unstable(window(50, 124, 47, 42, 48)));
    }

    @Test
    void pauseFollowedByABurstIsUnstable() {
        assertTrue(AimTiming.unstable(window(50, 49, 146, 44, 9, 51)));
        assertTrue(AimTiming.unstable(window(50, 49, 241)));
    }

    @Test
    void gapBeforeTheWindowDoesNotKeepItUnstable() {
        assertFalse(AimTiming.unstable(window(250, 50, 47, 52, 49)));
    }

    @Test
    void shortHitchOnlyIsolatesTheAffectedAttackNotTheWholeFight() {
        var samples = window(350, 50, 140, 50, 10, 50, 50, 50);
        var far = attackedAt(samples, 6);
        assertTrue(far.disturbed());
        assertFalse(far.diagnosticOnly());
        assertFalse(far.severe());
        var near = attackedAt(samples, 4);
        assertEquals(140, near.maxGapMs());
        assertEquals(0, near.stalls());
        assertEquals(1, near.catchups());
        assertTrue(near.nearAttack());
        assertTrue(near.diagnosticOnly());
        assertFalse(near.severe());
    }

    @Test
    void retainsSevereLagIsolationAndIgnoresUnpairedOrDistantJitter() {
        assertTrue(AimTiming.inspect(window(50, 350, 50)).severe());
        assertTrue(AimTiming.inspect(window(50, 200, 10)).severe());
        assertFalse(AimTiming.inspect(window(50, 199, 10)).severe());
        assertFalse(AimTiming.unstable(window(50, 139, 0, 3)));
        assertFalse(AimTiming.unstable(window(50, 239, 51, 50, 4)));
        assertFalse(AimTiming.unstable(window(50, 151, 11, 12)));
        assertTrue(attackedAt(window(50, 50, 240), 0).diagnosticOnly());
        assertFalse(attackedAt(window(50, 50, 50), 2).diagnosticOnly());
    }

    private static AimTiming attackedAt(List<RotationSample> samples, int tick) {
        double[] raw = RotationWindowCodec.encode(samples);
        raw[tick * RotationWindowCodec.CHANNELS.size() + RotationWindowCodec.CHANNELS.indexOf("attacked")] = 1;
        return AimTiming.fromTicks(raw);
    }

    private static List<RotationSample> window(long... gaps) {
        return Arrays.stream(gaps).mapToObj(ms -> new RotationSample(
                0F, 0F, false, Double.NaN, false, 255, null,
                Double.NaN, Double.NaN, Double.NaN, -1, 0, false, true, false, 0D, ms)).toList();
    }
}
