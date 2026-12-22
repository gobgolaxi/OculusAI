package me.everyone.oculusai.check.engine.world;

import me.everyone.oculusai.check.engine.physics.PhysicsConstants;
public record EnvironmentSnapshot(
        double groundFriction,
        boolean onIce,
        boolean onSlime,
        boolean onSoulBlock,
        boolean inWater,
        boolean inFlowingWater,
        double waterFlowX,
        double waterFlowZ,
        boolean aboveLiquid,
        boolean inBubbleColumn,
        boolean inLava,
        boolean onClimbable,
        boolean underCeiling,
        boolean nearWall,
        boolean nearGround,
        boolean inWebOrSlowBlock,
        boolean nearStairsOrSlab,
        int depthStriderLevel,
        int soulSpeedLevel
) {
    public static final EnvironmentSnapshot DEFAULT = new EnvironmentSnapshot(
            PhysicsConstants.DEFAULT_GROUND_FRICTION,
            false, false, false, false, false, 0.0D, 0.0D, false, false, false, false,
            false, false, true, false, false, 0, 0
    );
}
