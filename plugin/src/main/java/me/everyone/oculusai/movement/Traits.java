package me.everyone.oculusai.movement;

/**
 * Server-controlled values that shape movement: attributes, effects and equipment.
 * {@code speed} excludes the sprint bonus, which the client applies on its own.
 * Effect levels are amplifier + 1, zero when absent.
 */
public record Traits(double speed, double jumpStrength, double gravity, double stepHeight,
                     double sneakSpeed, double waterEfficiency, double movementEfficiency, double scale,
                     int jumpBoost, int levitation, boolean slowFalling, boolean dolphinsGrace,
                     boolean weaving, boolean snowBoots) {

    public static final Traits DEFAULT = new Traits(0.1F, 0.42F, 0.08D, 0.6D, 0.3D, 0.0D, 0.0D, 1.0D,
            0, 0, false, false, false, false);

    Traits withSpeed(double value) {
        return new Traits(value, jumpStrength, gravity, stepHeight, sneakSpeed, waterEfficiency, movementEfficiency,
                scale, jumpBoost, levitation, slowFalling, dolphinsGrace, weaving, snowBoots);
    }

    float walkSpeed(boolean sprinting) {
        return (float) (sprinting ? speed * (1.0D + 0.3F) : speed);
    }
}
