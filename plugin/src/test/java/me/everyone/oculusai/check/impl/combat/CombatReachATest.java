package me.everyone.oculusai.check.impl.combat;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import me.everyone.oculusai.player.combat.MeleeReach;
import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;

final class CombatReachATest {

    @Test
    void allowsExactlyThreeBlocksToTheHitboxRatherThanTheCenter() {
        BoundingBox target = new BoundingBox(3.0D, 0.0D, -0.3D, 3.6D, 1.8D, 0.3D);
        assertTrue(MeleeReach.withinReach(eye(0, 1.62D, 0), target));
    }

    @Test
    void rejectsEvenSlightlyMoreThanThreeBlocks() {
        BoundingBox target = new BoundingBox(3.000001D, 0, -0.3D, 3.600001D, 1.8D, 0.3D);
        assertFalse(MeleeReach.withinReach(eye(0, 1.62D, 0), target));
    }

    @Test
    void measuresDiagonalDistanceToTheCorner() {
        assertTrue(MeleeReach.withinReach(eye(0, 1.62D, 0),
                new BoundingBox(1.8D, 0, 2.4D, 2.4D, 1.8D, 3.0D)));
        assertFalse(MeleeReach.withinReach(eye(0, 1.62D, 0),
                new BoundingBox(2.2D, 0, 2.2D, 2.8D, 1.8D, 2.8D)));
    }

    @Test
    void includesVerticalSeparation() {
        BoundingBox target = new BoundingBox(-0.3D, 0, -0.3D, 0.3D, 1.8D, 0.3D);
        assertTrue(MeleeReach.withinReach(eye(0, 4.8D, 0), target));
        assertFalse(MeleeReach.withinReach(eye(0, 4.800001D, 0), target));
        assertFalse(MeleeReach.withinReach(eye(2.8D, 4, 0), target));
    }

    @Test
    void usesActualEyeHeightAndSwimmingHitbox() {
        BoundingBox swimmingTarget = new BoundingBox(2.9D, 0, -0.3D, 3.5D, 0.6D, 0.3D);
        assertTrue(MeleeReach.withinReach(eye(0, 0.4D, 0), swimmingTarget));
        assertFalse(MeleeReach.withinReach(eye(0, 1.62D, 0), swimmingTarget));
    }

    @Test
    void supportsLargeAndSmallEntityHitboxes() {
        assertTrue(MeleeReach.withinReach(eye(0, 1.62D, 0),
                new BoundingBox(2.9D, 0, -2, 6.9D, 5, 2)));
        assertFalse(MeleeReach.withinReach(eye(0, 1.62D, 0),
                new BoundingBox(3.1D, 0, -0.1D, 3.3D, 0.2D, 0.1D)));
    }

    @Test
    void allowsEyesInsideTheHitbox() {
        assertTrue(MeleeReach.withinReach(eye(0, 1.62D, 0),
                new BoundingBox(-0.3D, 0, -0.3D, 0.3D, 1.8D, 0.3D)));
    }

    @Test
    void handlesNegativeWorldCoordinates() {
        assertTrue(MeleeReach.withinReach(eye(-100, 65.62D, -100),
                new BoundingBox(-103.6D, 64, -100.3D, -103, 65.8D, -99.7D)));
        assertFalse(MeleeReach.withinReach(eye(-100, 65.62D, -100),
                new BoundingBox(-103.61D, 64, -100.3D, -103.01D, 65.8D, -99.7D)));
    }

    @Test
    void rejectsNonFiniteEyeCoordinates() {
        BoundingBox target = new BoundingBox(-0.3D, 0, -0.3D, 0.3D, 1.8D, 0.3D);
        assertFalse(MeleeReach.withinReach(eye(Double.NaN, 1.62D, 0), target));
        assertFalse(MeleeReach.withinReach(eye(0, Double.POSITIVE_INFINITY, 0), target));
    }

    private static Location eye(double x, double y, double z) {
        return new Location(null, x, y, z);
    }
}
