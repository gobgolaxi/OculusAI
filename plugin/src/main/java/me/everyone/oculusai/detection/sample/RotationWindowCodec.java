package me.everyone.oculusai.detection.sample;

import java.util.List;

public final class RotationWindowCodec {

    public static final List<String> CHANNELS =
            List.of("yaw", "pitch", "attacked", "aim_error", "ticks_since_attack", "teleport",
                    "target_angle", "target_edge_angle", "target_distance", "target_id", "targets_near",
                    "swung_empty", "on_ground", "sprinting", "speed", "since_last_ms",
                    "signed_yaw_error", "signed_pitch_error", "target_angular_vel", "gcd_residual");

    public static final double MISSING = -1.0D;

    private RotationWindowCodec() {}

    public static double[] encode(List<RotationSample> window) {
        int channels = CHANNELS.size();
        double[] flat = new double[window.size() * channels];
        for (int i = 0; i < window.size(); i++) {
            writeTick(window.get(i), flat, i * channels);
        }
        return flat;
    }

    public static void writeTick(RotationSample sample, double[] out, int offset) {
        int at = offset;
        out[at++] = sample.yaw();
        out[at++] = sample.pitch();
        out[at++] = sample.attacked() ? 1.0D : 0.0D;
        out[at++] = finite(sample.aimError());
        out[at++] = sample.ticksSinceAttack();
        out[at++] = sample.teleport() ? 1.0D : 0.0D;
        out[at++] = finite(sample.targetAngle());
        out[at++] = finite(sample.targetEdgeAngle());
        out[at++] = finite(sample.targetDistance());
        out[at++] = sample.targetId();
        out[at++] = sample.targetsNear();
        out[at++] = sample.swungEmpty() ? 1.0D : 0.0D;
        out[at++] = sample.onGround() ? 1.0D : 0.0D;
        out[at++] = sample.sprinting() ? 1.0D : 0.0D;
        out[at++] = finite(sample.speed());
        out[at++] = sample.sinceLastMs();
        out[at++] = finiteZero(sample.signedYawError());
        out[at++] = finiteZero(sample.signedPitchError());
        out[at++] = finiteZero(sample.targetAngularVel());
        out[at] = finite(sample.gcdResidual());
    }

    private static double finite(double value) {
        return Double.isFinite(value) ? value : MISSING;
    }

    private static double finiteZero(double value) {
        return Double.isFinite(value) ? value : 0.0D;
    }
}
