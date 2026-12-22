package me.everyone.oculusai.check.engine.physics;

/** Deterministic vanilla movement equations, independent of packet and Bukkit state. */
public final class MovementPhysics {
    private MovementPhysics() {}

    public static int supportBlockY(double feetY) {
        return (int) Math.floor(feetY - 0.001D);
    }

    public record Velocity(double x, double y, double z) {}

    public static double horizontalResidual(double dx, double dz, double previousX,
            double previousZ, double friction, double acceleration) {
        double curSpeed = Math.hypot(dx, dz);
        if (curSpeed <= acceleration + 1.0E-6D) {
            return 0.0D;
        }
        double prevSpeed = Math.hypot(previousX, previousZ);
        if (prevSpeed > 1.0E-6D) {
            double ux = previousX / prevSpeed;
            double uz = previousZ / prevSpeed;
            double along = dx * ux + dz * uz;
            double perp = Math.abs(dx * uz - dz * ux);
            if (along >= -1.0E-6D && along <= prevSpeed * friction + 1.0E-6D && perp <= acceleration) {
                return 0.0D;
            }
        }
        return Math.max(0.0D, Math.hypot(dx - previousX * friction,
                dz - previousZ * friction) - acceleration);
    }

    public static Velocity glide(double x, double y, double z, float yaw, float pitch,
            double gravity, boolean slowFalling) {
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double cos = Math.cos(pitchRadians);
        double lift = cos * cos;
        double horizontal = Math.hypot(x, z);
        double lookX = -Math.sin(yawRadians) * cos;
        double lookZ = Math.cos(yawRadians) * cos;
        double lookHorizontal = Math.hypot(lookX, lookZ);
        double appliedGravity = slowFalling && y <= 0.0D ? Math.min(gravity, 0.01D) : gravity;
        y += appliedGravity * (-1.0D + lift * 0.75D);
        if (lookHorizontal > 1.0E-8D) {
            double directionX = lookX / lookHorizontal;
            double directionZ = lookZ / lookHorizontal;
            if (y < 0.0D) {
                double descentLift = -y * 0.1D * lift;
                x += directionX * descentLift;
                z += directionZ * descentLift;
                y += descentLift;
            }
            if (pitch < 0.0F) {
                double climb = horizontal * -Math.sin(pitchRadians) * 0.04D;
                x -= directionX * climb;
                z -= directionZ * climb;
                y += climb * 3.2D;
            }
            x += (directionX * horizontal - x) * 0.1D;
            z += (directionZ * horizontal - z) * 0.1D;
        }
        return new Velocity(x * 0.99D, y * 0.98D, z * 0.99D);
    }
}
