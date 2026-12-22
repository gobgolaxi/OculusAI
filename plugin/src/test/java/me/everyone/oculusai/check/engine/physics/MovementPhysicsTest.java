package me.everyone.oculusai.check.engine;

import me.everyone.oculusai.check.engine.physics.MovementPhysics;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class MovementPhysicsTest {
    @Test void legalAirStrafeAndMomentumDoNotTriggerResidual() {
        double friction = 0.91D;
        for (int angle = 0; angle < 360; angle += 15) {
            double radians = Math.toRadians(angle);
            assertEquals(0.0D, MovementPhysics.horizontalResidual(
                    .3D * friction + Math.sin(radians) * .026D,
                    .1D * friction + Math.cos(radians) * .026D,
                    .3D, .1D, friction, .038D), 1E-10D);
        }
    }

    @Test void sidewaysSnapIsDetectedEvenWithoutSpeedIncrease() {
        assertTrue(MovementPhysics.horizontalResidual(0, .3D, .3D, 0, .91D, .038D) > .3D);
    }

    @Test void unchangedHeadingAndGroundBrakingAreLegal() {
        assertEquals(0, MovementPhysics.horizontalResidual(.3D * .91D, 0, .3D, 0, .91D, .038D));
        assertEquals(0, MovementPhysics.horizontalResidual(.3D * .546D - .13D, 0, .3D, 0, .546D, .157D));
    }

    @Test void suddenStopOrForwardDecelerationDoesNotTriggerResidual() {
        assertEquals(0, MovementPhysics.horizontalResidual(0, 0, .20D, 0, .91D, .043D));
        assertEquals(0, MovementPhysics.horizontalResidual(.05D, .01D, .25D, 0, .91D, .043D));
        assertTrue(MovementPhysics.horizontalResidual(-.25D, 0, .25D, 0, .91D, .043D) > .4D);
    }

    @Test void levelGlideHasLiftAndVanillaDrag() {
        var motion = MovementPhysics.glide(0, 0, 1, 0, 0, .08D, false);
        assertEquals(0, motion.x(), 1E-10D);
        assertEquals(-.01764D, motion.y(), 1E-8D);
        assertEquals(.991782D, motion.z(), 1E-8D);
    }

    @Test void PullingUpConvertsHorizontalMomentumIntoLift() {
        var level = MovementPhysics.glide(0, -.1D, 1, 0, 0, .08D, false);
        var climbing = MovementPhysics.glide(0, -.1D, 1, 0, -30, .08D, false);
        assertTrue(climbing.y() > level.y());
        assertTrue(climbing.z() < level.z());
    }

    @Test void slowFallingAppliesOnlyWhenStartingDownward() {
        var regular = MovementPhysics.glide(0, 0, 1, 0, 0, .08D, false);
        var slow = MovementPhysics.glide(0, 0, 1, 0, 0, .08D, true);
        assertTrue(slow.y() > regular.y());
        assertEquals(MovementPhysics.glide(0, .4D, 1, 0, 0, .08D, false),
                MovementPhysics.glide(0, .4D, 1, 0, 0, .08D, true));
    }

    @Test void verticalDivesAndYawWrapRemainFinite() {
        for (int pitch = -90; pitch <= 90; pitch++) {
            var motion = MovementPhysics.glide(.5D, -1.5D, 1.8D, 180, pitch, .08D, false);
            assertTrue(Double.isFinite(motion.x()) && Double.isFinite(motion.y()) && Double.isFinite(motion.z()));
        }
        var a = MovementPhysics.glide(.5D, -.2D, 1, -180, 20, .08D, false);
        var b = MovementPhysics.glide(.5D, -.2D, 1, 180, 20, .08D, false);
        assertEquals(a.x(), b.x(), 1E-10D);
        assertEquals(a.z(), b.z(), 1E-10D);
    }

    @Test void glideEntryAndExitHaveFiniteGracePeriods() {
        var state = new CheckState();
        for (int i = 0; i < 4; i++) assertTrue(state.updateGliding(true, 0L));
        assertFalse(state.updateGliding(true, 1_000_000_000L));
        for (int i = 0; i < 8; i++) assertTrue(state.updateGliding(false, 1_000_000_000L));
        assertFalse(state.updateGliding(false, 2_000_000_000L));
        assertTrue(state.updateGliding(true, 0L));
    }
}
