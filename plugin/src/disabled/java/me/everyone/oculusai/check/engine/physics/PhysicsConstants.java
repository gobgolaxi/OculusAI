package me.everyone.oculusai.check.engine.physics;

public final class PhysicsConstants {

    private PhysicsConstants() {
    }

    public static final double GRAVITY = 0.08D;
    public static final double SLOW_FALLING_GRAVITY = 0.01D;
    public static final double VERTICAL_DRAG = 0.98D;

    public static final double AIR_FRICTION = 0.91D;
    public static final double DEFAULT_GROUND_FRICTION = 0.6D;
    public static final double SLIME_FRICTION = 0.8D;
    public static final double ICE_FRICTION = 0.98D;
    public static final double BLUE_ICE_FRICTION = 0.989D;

    public static final double BASE_WALK_SPEED = 0.2873D;
    public static final double SNEAK_MAX_SPEED = 0.155D;
    public static final double USE_ITEM_MAX_SPEED = 0.115D;
    public static final double SPRINT_JUMP_BOOST = 0.205D;
    public static final double CEILING_JUMP_BOOST = 0.22D;
    public static final double AIR_CONTROL_BASE = 0.026D;

    public static final double WATER_DRAG = 0.8D;
    public static final double WATER_BASE_SPEED = 0.195D;
    public static final double WATER_DEPTH_STRIDER_STEP = 0.085D;
    public static final double WATER_MAX_UP = 0.22D;

    public static final double LAVA_DRAG = 0.5D;
    public static final double LAVA_BASE_SPEED = 0.16D;

    public static final double CLIMBABLE_MAX_UP = 0.24D;
    public static final double CLIMBABLE_MAX_HORIZONTAL = 0.26D;

    public static final double SPEED_POTION_MULT = 0.2D;
    public static final double SLOWNESS_POTION_MULT = 0.15D;
    public static final double JUMP_IMPULSE = 0.42D;
    public static final double JUMP_BOOST_STEP = 0.1D;

    public static final double HORIZONTAL_EPSILON = 0.002D;
    public static final double VERTICAL_EPSILON = 0.010D;
}
