package me.everyone.oculusai.npc;

public record NpcOptions(
        double health,
        boolean stationary,
        boolean invulnerable,
        double distance,
        double speed,
        boolean attacking,
        boolean jumping,
        boolean knockback) {

    public static final double DEFAULT_DISTANCE = 1.5D;
    public static final double MIN_DISTANCE = 0.8D;
    public static final double MAX_DISTANCE = 6.0D;

    public static final double DEFAULT_SPEED = 1.0D;
    public static final double MIN_SPEED = 0.2D;
    public static final double MAX_SPEED = 2.5D;

    public static final NpcOptions DEFAULT = new NpcOptions(
            -1.0D, false, true, DEFAULT_DISTANCE, DEFAULT_SPEED, true, true, true);

    public NpcOptions {
        distance = clampDistance(distance);
        speed = clampSpeed(speed);
    }

    public NpcOptions(double health, boolean stationary, boolean invulnerable) {
        this(health, stationary, invulnerable, DEFAULT_DISTANCE, DEFAULT_SPEED, true, true, true);
    }

    public boolean endless() {
        return invulnerable;
    }

    public NpcOptions withHealth(double value) {
        return new NpcOptions(value, stationary, invulnerable, distance, speed, attacking, jumping, knockback);
    }

    public NpcOptions withStationary(boolean value) {
        return new NpcOptions(health, value, invulnerable, distance, speed, attacking, jumping, knockback);
    }

    public NpcOptions withInvulnerable(boolean value) {
        return new NpcOptions(health, stationary, value, distance, speed, attacking, jumping, knockback);
    }

    public NpcOptions withDistance(double value) {
        return new NpcOptions(health, stationary, invulnerable, value, speed, attacking, jumping, knockback);
    }

    public NpcOptions withSpeed(double value) {
        return new NpcOptions(health, stationary, invulnerable, distance, value, attacking, jumping, knockback);
    }

    public NpcOptions withAttacking(boolean value) {
        return new NpcOptions(health, stationary, invulnerable, distance, speed, value, jumping, knockback);
    }

    public NpcOptions withJumping(boolean value) {
        return new NpcOptions(health, stationary, invulnerable, distance, speed, attacking, value, knockback);
    }

    public NpcOptions withKnockback(boolean value) {
        return new NpcOptions(health, stationary, invulnerable, distance, speed, attacking, jumping, value);
    }

    public static double clampDistance(double value) {
        if (!Double.isFinite(value) || value <= 0.0D) {
            return DEFAULT_DISTANCE;
        }
        return Math.round(Math.max(MIN_DISTANCE, Math.min(MAX_DISTANCE, value)) * 100.0D) / 100.0D;
    }

    public static double clampSpeed(double value) {
        if (!Double.isFinite(value) || value <= 0.0D) {
            return DEFAULT_SPEED;
        }
        return Math.round(Math.max(MIN_SPEED, Math.min(MAX_SPEED, value)) * 100.0D) / 100.0D;
    }
}
