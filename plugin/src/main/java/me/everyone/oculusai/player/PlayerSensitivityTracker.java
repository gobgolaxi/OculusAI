package me.everyone.oculusai.player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Tracks per-player mouse sensitivity estimation (zero-alloc primitive ring) and top-3 peak probabilities. */
public final class PlayerSensitivityTracker {

    private static final int MAX_SAMPLES = 12;

    private final List<Double> topProbabilities = new ArrayList<>(3);
    private final int[] sensitivityRing = new int[MAX_SAMPLES];
    private final int[] scratchSort = new int[MAX_SAMPLES];
    private int sensitivityHead;
    private int sensitivityCount;

    public void recordProbability(double value) {
        if (Double.isFinite(value) && value >= 0 && value <= 1) {
            synchronized (topProbabilities) {
                topProbabilities.add(value);
                topProbabilities.sort(Collections.reverseOrder());
                if (topProbabilities.size() > 3) {
                    topProbabilities.remove(3);
                }
            }
        }
    }

    public List<Double> topProbabilities() {
        synchronized (topProbabilities) {
            return List.copyOf(topProbabilities);
        }
    }

    public void sampleSensitivity(double rotationStep, double error) {
        if (!Double.isFinite(rotationStep) || !(error <= 0.025D)
                || rotationStep < 0.0095D || rotationStep > 0.615D) {
            return;
        }
        int percent = (int) Math.round(200 * (Math.cbrt(rotationStep / 1.2D) - 0.2D) / 0.6D);
        synchronized (sensitivityRing) {
            sensitivityRing[sensitivityHead] = percent;
            sensitivityHead = (sensitivityHead + 1) % MAX_SAMPLES;
            if (sensitivityCount < MAX_SAMPLES) {
                sensitivityCount++;
            }
        }
    }

    public int estimatedSensitivity() {
        synchronized (sensitivityRing) {
            int n = sensitivityCount;
            if (n < 5) {
                return -1;
            }
            System.arraycopy(sensitivityRing, 0, scratchSort, 0, n);
            Arrays.sort(scratchSort, 0, n);
            int median = scratchSort[n / 2];
            int similar = 0;
            for (int i = 0; i < n; i++) {
                if (Math.abs(scratchSort[i] - median) <= 2) {
                    similar++;
                }
            }
            return similar >= 5 && similar * 4 >= n * 3 ? median : -1;
        }
    }
}
