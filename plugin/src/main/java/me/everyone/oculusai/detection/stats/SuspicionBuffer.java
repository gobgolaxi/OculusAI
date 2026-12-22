package me.everyone.oculusai.detection.stats;

import java.util.List;
import java.util.Locale;

public final class SuspicionBuffer {

    public static final String CUSUM = "cusum";
    public static final String LINEAR = "linear";
    public static final String EWMA = "ewma";
    public static final String DEFAULT_MODE = CUSUM;
    public static final List<String> MODES = List.of(CUSUM, LINEAR, EWMA);

    private static final double LLR_EPS = 0.01D;
    private static final double CUSUM_DRIFT = 0.35D;
    private static final double EWMA_ALPHA = 0.22D;

    private SuspicionBuffer() {
    }

    public static String normaliseMode(String raw) {
        if (raw == null) {
            return DEFAULT_MODE;
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "cusum", "llr", "llr-cusum", "llrcusum" -> CUSUM;
            case "linear", "lin", "classic", "default" -> LINEAR;
            case "ewma", "ema" -> EWMA;
            default -> DEFAULT_MODE;
        };
    }

    public static double add(double buffer, double probability, double suspicion,
                             double gain, double decay, double leak, double max,
                             double maxStep) {
        return add(LINEAR, buffer, probability, suspicion, gain, decay, leak, max, maxStep);
    }

    public static double add(String mode, double buffer, double probability, double suspicion,
                             double gain, double decay, double leak, double max,
                             double maxStep) {
        double safeMax = Math.max(0.1D, max);
        double safeBuf = Double.isFinite(buffer) ? Math.max(0.0D, buffer) : 0.0D;
        double safeProb = Double.isFinite(probability) ? clamp(probability, 0.0D, 1.0D) : 0.0D;

        String resolved = normaliseMode(mode);
        double next = switch (resolved) {
            case CUSUM -> stepCusum(safeBuf, safeProb, suspicion, gain, decay, maxStep);
            case EWMA -> stepEwma(safeBuf, safeProb, suspicion, safeMax, maxStep);
            default -> stepLinear(safeBuf, safeProb, suspicion, gain, decay, leak, maxStep);
        };

        if (Double.isNaN(next) || next < 0.0D) {
            next = 0.0D;
        }
        return Math.min(safeMax, next);
    }

    private static double stepCusum(double buffer, double probability, double suspicion,
                                    double gain, double decay, double maxStep) {
        double p = clamp(probability, LLR_EPS, 1.0D - LLR_EPS);
        double p0 = clamp(suspicion, 0.15D, 0.85D);
        double llr = Math.log(p / (1.0D - p)) - Math.log(p0 / (1.0D - p0));
        double evidence = llr - CUSUM_DRIFT;
        if (evidence > 0.0D) {
            double step = evidence * gain * 0.25D;
            return buffer + (maxStep > 0.0D ? Math.min(step, maxStep) : step);
        }
        return Math.max(0.0D, buffer + evidence * decay * 0.35D);
    }

    private static double stepEwma(double buffer, double probability, double suspicion,
                                   double max, double maxStep) {
        double target = 0.0D;
        if (probability > suspicion) {
            double span = Math.max(0.05D, 1.0D - suspicion);
            target = max * clamp((probability - suspicion) / span, 0.0D, 1.0D);
        }
        double next = (1.0D - EWMA_ALPHA) * buffer + EWMA_ALPHA * target;
        if (maxStep > 0.0D && next > buffer) {
            next = Math.min(next, buffer + maxStep);
        }
        return next;
    }

    private static double stepLinear(double buffer, double probability, double suspicion,
                                     double gain, double decay, double leak, double maxStep) {
        double distance = probability - suspicion;
        double next = buffer;
        if (distance > 0.0D) {
            double step = distance * gain;
            next += maxStep > 0.0D ? Math.min(step, maxStep) : step;
        } else {
            next += distance * decay;
            next *= 1.0D - clamp(leak, 0.0D, 0.95D);
        }
        return next;
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}
