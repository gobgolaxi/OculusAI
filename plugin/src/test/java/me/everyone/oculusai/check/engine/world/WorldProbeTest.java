package me.everyone.oculusai.check.engine.world;

import me.everyone.oculusai.check.engine.physics.MovementPhysics;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WorldProbeTest {
    @Test void samplesThinSupportInsteadOfAirBelowIt() {
        assertEquals(64, MovementPhysics.supportBlockY(64.0625));
        assertEquals(64, MovementPhysics.supportBlockY(64.125));
        assertEquals(64, MovementPhysics.supportBlockY(64.5));
    }

    @Test void samplesBelowFullBlockBoundaryIncludingNegativeHeights() {
        assertEquals(63, MovementPhysics.supportBlockY(64));
        assertEquals(-2, MovementPhysics.supportBlockY(-1));
        assertEquals(-1, MovementPhysics.supportBlockY(-.9375));
    }
}

