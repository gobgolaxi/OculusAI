package me.everyone.oculusai.player;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import me.everyone.oculusai.util.player.MeleeHitbox;
import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

final class MeleeHitboxTest {
    private static BoundingBox target() {
        return new BoundingBox(-0.3D, 0, 2.4D, 0.3D, 1.8D, 3.0D);
    }

    @Test
    void acceptsCenterAndOriginalEdges() {
        assertTrue(MeleeHitbox.intersects(eye(0, 1.62D, 0), target(), 0));
        assertTrue(MeleeHitbox.intersects(eye(0.3D, 1.62D, 0), target(), 0));
    }

    @Test
    void acceptsTinyMissesButRejectsMoreThanThreeHundredths() {
        assertTrue(MeleeHitbox.intersects(eye(0.329D, 1.62D, 0), target(), 0.03D));
        assertFalse(MeleeHitbox.intersects(eye(0.331D, 1.62D, 0), target(), 0.03D));
        assertFalse(MeleeHitbox.intersects(eye(0.301D, 1.62D, 0), target(), 0));
    }

    @Test
    void cannotRestoreTheOldLargeHitboxExpansion() {
        assertFalse(MeleeHitbox.intersects(eye(0.34D, 1.62D, 0), target(), 0.5D));
    }

    @Test
    void rejectsLookingAwayOrAboveTheTarget() {
        Location away = eye(0, 1.62D, 0);
        away.setDirection(new Vector(0, 0, -1));
        assertFalse(MeleeHitbox.intersects(away, target(), 0.03D));
        Location above = eye(0, 1.62D, 0);
        above.setDirection(new Vector(0, 1, 1));
        assertFalse(MeleeHitbox.intersects(above, target(), 0.03D));
    }

    @Test
    void expansionDoesNotExtendReachPastThreeBlocks() {
        assertFalse(MeleeHitbox.intersects(eye(0, 1.62D, 0),
                new BoundingBox(-0.3D, 0, 3.01D, 0.3D, 1.8D, 3.61D), 0.03D));
    }

    @Test
    void rejectsRayIntersectionBeyondThreeEvenIfNearestPointIsClose() {
        Location eye = eye(0, 1.62D, 0);
        eye.setDirection(new Vector(2.9D, 0, 1));
        assertFalse(MeleeHitbox.intersects(eye,
                new BoundingBox(2.9D, 0, -1, 3.5D, 1.8D, 1), 0));
    }

    @Test
    void acceptsOverlappingHitboxes() {
        assertTrue(MeleeHitbox.intersects(eye(0, 1.62D, 2.5D), target(), 0));
    }

    @Test
    void respectsShortTargetsAndActualEyeHeight() {
        BoundingBox swimming = new BoundingBox(-0.3D, 0, 2.4D, 0.3D, 0.6D, 3);
        assertFalse(MeleeHitbox.intersects(eye(0, 1.62D, 0), swimming, 0.03D));
        assertTrue(MeleeHitbox.intersects(eye(0, 0.4D, 0), swimming, 0.03D));
    }

    @Test
    void doesNotMutateTheServerHitbox() {
        BoundingBox box = target();
        BoundingBox original = box.clone();
        MeleeHitbox.intersects(eye(0, 1.62D, 0), box, 0.03D);
        assertEquals(original, box);
    }

    @Test
    void rejectsInvalidPositionAndRotation() {
        assertFalse(MeleeHitbox.intersects(eye(Double.NaN, 1.62D, 0), target(), 0.03D));
        Location invalid = eye(0, 1.62D, 0);
        invalid.setYaw(Float.NaN);
        assertFalse(MeleeHitbox.intersects(invalid, target(), 0.03D));
    }

    private static Location eye(double x, double y, double z) {
        return new Location(null, x, y, z);
    }
}
