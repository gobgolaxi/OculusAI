package me.everyone.oculusai.detection.sample;

public record RotationSample(float yaw, float pitch, boolean attacked, double aimError,
                             boolean teleport, int ticksSinceAttack, AttackMoment moment,
                             double targetAngle, double targetEdgeAngle,
                             double targetDistance, int targetId, int targetsNear,
                             boolean swungEmpty, boolean onGround, boolean sprinting,
                             double speed, long sinceLastMs,
                             double signedYawError, double signedPitchError,
                             double targetAngularVel, double gcdResidual) {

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
                false, true, false, 0.0D, 50L,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN);
    }

    public RotationSample(float yaw, float pitch, boolean attacked, double aimError,
                          boolean teleport, int ticksSinceAttack, AttackMoment moment,
                          double targetAngle, double targetEdgeAngle,
                          double targetDistance, int targetId, int targetsNear,
                          boolean swungEmpty, boolean onGround, boolean sprinting,
                          double speed, long sinceLastMs) {
        this(yaw, pitch, attacked, aimError, teleport, ticksSinceAttack, moment,
                targetAngle, targetEdgeAngle, targetDistance, targetId, targetsNear,
                swungEmpty, onGround, sprinting, speed, sinceLastMs,
                Double.NaN, Double.NaN, Double.NaN, Double.NaN);
    }

    public boolean crit() {
        return moment != null && moment.crit();
    }
}
