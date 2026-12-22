package me.everyone.oculusai.detection.stats;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class RunningStats {

    private final String[] names;
    private final double[] means;
    private final double[] squaredDistance;
    private final int horizon;
    private final double alpha;
    private long count;

    public RunningStats(String[] names) {
        this(names, 0);
    }

    public RunningStats(String[] names, int horizon) {
        this.names = names.clone();
        this.means = new double[names.length];
        this.squaredDistance = new double[names.length];
        this.horizon = Math.max(0, horizon);
        this.alpha = this.horizon > 0 ? 2.0D / (this.horizon + 1.0D) : 0.0D;
    }

    public synchronized void add(double[] values) {
        if (values.length != means.length) {
            return;
        }
        count++;
        if (horizon > 0) {
            addDecaying(values);
            return;
        }
        for (int i = 0; i < values.length; i++) {
            double value = values[i];
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                continue;
            }
            double delta = value - means[i];
            means[i] += delta / count;
            squaredDistance[i] += delta * (value - means[i]);
        }
    }

    private void addDecaying(double[] values) {
        boolean first = count == 1;
        for (int i = 0; i < values.length; i++) {
            double value = values[i];
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                continue;
            }
            if (first) {
                means[i] = value;
                squaredDistance[i] = 0.0D;
                continue;
            }
            double delta = value - means[i];
            means[i] += alpha * delta;
            squaredDistance[i] = (1.0D - alpha) * (squaredDistance[i] + alpha * delta * delta);
        }
    }

    public synchronized long count() {
        return count;
    }

    public int horizon() {
        return horizon;
    }

    public synchronized void reset() {
        count = 0;
        Arrays.fill(means, 0.0D);
        Arrays.fill(squaredDistance, 0.0D);
    }

    public synchronized Map<String, Double> toMap() {
        Map<String, Double> map = new LinkedHashMap<>();
        for (int i = 0; i < names.length; i++) {
            map.put(names[i] + "_run_mean", count == 0 ? 0.0D : means[i]);
        }
        for (int i = 0; i < names.length; i++) {
            double variance;
            if (count == 0) {
                variance = 0.0D;
            } else if (horizon > 0) {
                variance = squaredDistance[i];
            } else {
                variance = squaredDistance[i] / count;
            }
            map.put(names[i] + "_run_std", Math.sqrt(Math.max(0.0D, variance)));
        }
        return map;
    }
}
