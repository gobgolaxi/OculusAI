package me.everyone.oculusai.detection;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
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

    private static List<RotationSample> window(long... gaps) {
        return Arrays.stream(gaps).mapToObj(ms -> new RotationSample(
                0F, 0F, false, Double.NaN, false, 255, null,
                Double.NaN, Double.NaN, Double.NaN, -1, 0, false, true, false, 0D, ms)).toList();
    }
}
