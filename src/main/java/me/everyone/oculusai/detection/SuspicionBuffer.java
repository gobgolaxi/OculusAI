package me.everyone.oculusai.detection;

public final class SuspicionBuffer {

    private SuspicionBuffer() {
    }

    public static double add(double buffer, double probability, double suspicion,
                             double gain, double decay, double leak, double max,
                             double maxStep) {
        double distance = probability - suspicion;
        double next = buffer;
        if (distance > 0.0D) {
            double step = distance * gain;
            next += maxStep > 0.0D ? Math.min(step, maxStep) : step;
        } else {
            next += distance * decay;
            next *= 1.0D - clamp(leak, 0.0D, 0.95D);
        }
        if (Double.isNaN(next) || next < 0.0D) {
            next = 0.0D;
        }
        return Math.min(Math.max(0.1D, max), next);
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
