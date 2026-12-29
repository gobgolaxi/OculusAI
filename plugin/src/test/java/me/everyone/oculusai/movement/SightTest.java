package me.everyone.oculusai.movement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SightTest {

    private static final double[] BOX = {-0.3D, 0.0D, 2.7D, 0.3D, 1.8D, 3.3D};

    @Test
    void measuresDistanceAndMiss() {
        Ray ahead = Ray.of(0.0D, 1.62D, 0.0D, 0.0F, 0.0F);
        assertEquals(2.7D, ahead.enter(BOX, 0.0D), 1.0E-6D);
        Ray beside = ahead.moved(0.4D, 0.0D, 0.0D);
        assertTrue(Double.isNaN(beside.enter(BOX, 0.0D)));
        assertEquals(0.1D, beside.miss(BOX, 1.0D), 1.0E-4D);
        assertEquals(0.0D, ahead.moved(0.0D, 0.0D, 3.0D).enter(BOX, 0.0D));
        assertTrue(Double.isNaN(Ray.of(0.0D, 1.62D, 0.0D, 180.0F, 0.0F).enter(BOX, 0.0D)));
    }

    @Test
    void glidesOverThreeTicksOnceTheReportArrived() {
        Seen seen = new Seen(0.0D, 64.0D, 0.0D);
        seen.move(5L, (short) (3 * 4096), (short) 0, (short) 0);
        seen.arrive(3L);
        seen.tick();
        assertArrayEquals(new double[] {0.0D, 64.0D, 0.0D, 0.0D, 64.0D, 0.0D}, seen.region(), 1.0E-9D);
        // Sent before ping 5, after ping 4: maybe here, maybe not.
        seen.arrive(4L);
        seen.tick();
        assertArrayEquals(new double[] {0.0D, 64.0D, 0.0D, 1.0D, 64.0D, 0.0D}, seen.region(), 1.0E-9D);
        seen.arrive(5L);
        seen.tick();
        assertArrayEquals(new double[] {1.0D, 64.0D, 0.0D, 2.0D, 64.0D, 0.0D}, seen.region(), 1.0E-9D);
        for (int i = 0; i < 3; i++) {
            seen.tick();
        }
        assertArrayEquals(new double[] {3.0D, 64.0D, 0.0D, 3.0D, 64.0D, 0.0D}, seen.region(), 1.0E-9D);
    }

    @Test
    void keepsTheCornerATargetTurnedAt() {
        Seen seen = new Seen(0.0D, 64.0D, 0.0D);
        seen.put(5L, 3.0D, 64.0D, 0.0D);
        seen.put(6L, 0.0D, 64.0D, 3.0D);
        seen.arrive(5L);
        seen.tick();
        assertTrue(seen.region()[3] >= 3.0D);
    }
}
