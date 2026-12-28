package me.everyone.oculusai.check.impl.combat;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class CombatWallATest {
    @Test void cornerCrossingDoesNotVisitSideBlocks() {
        assertEquals(5, CombatWallA.crossingAxes(.5, Double.POSITIVE_INFINITY, .5));
        assertEquals(7, CombatWallA.crossingAxes(.5, .5, .5));
    }

    @Test void genuineIntersectionStillVisitsTheFirstBlock() {
        assertEquals(1, CombatWallA.crossingAxes(.5, .8, .50001));
        assertEquals(2, CombatWallA.crossingAxes(.8, .5, .7));
        assertEquals(4, CombatWallA.crossingAxes(Double.POSITIVE_INFINITY, .8, .5));
    }
}
