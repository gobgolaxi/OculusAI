package me.everyone.oculusai.detection;

public record RotationSample(float yaw, float pitch, boolean attacked, double aimError,
                             boolean teleport, int ticksSinceAttack, AttackMoment moment,
                             double targetAngle, double targetEdgeAngle,
                             double targetDistance, int targetId, int targetsNear,
                             boolean swungEmpty, boolean onGround, boolean sprinting,
                             double speed, long sinceLastMs) {

    public RotationSample(float yaw, float pitch, boolean attacked, double aimError) {
        this(yaw, pitch, attacked, aimError, false, 255, null);
    }

    public RotationSample(float yaw, float pitch, boolean attacked, double aimError,
                          AttackMoment moment) {
        this(yaw, pitch, attacked, aimError, false, 255, moment);
    }

    public RotationSample(float yaw, float pitch, boolean attacked, double aimError,
                          boolean teleport, int ticksSinceAttack, AttackMoment moment) {
        this(yaw, pitch, attacked, aimError, teleport, ticksSinceAttack, moment,
                Double.NaN, Double.NaN, Double.NaN, -1, 0,
                false, true, false, 0.0D, 50L);
    }

    public boolean crit() {
        return moment != null && moment.crit();
    }
}
