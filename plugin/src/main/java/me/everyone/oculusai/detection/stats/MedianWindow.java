package me.everyone.oculusai.detection.stats;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;

public final class MedianWindow {

    private final Deque<Double> recent = new ArrayDeque<>();
    private final int size;

    public MedianWindow(int size) {
        this.size = Math.max(1, size);
    }

    public int size() {
        return size;
    }

    public synchronized double add(double value) {
        if (size <= 1) {
            return value;
        }
        recent.addLast(value);
        while (recent.size() > size) {
            recent.pollFirst();
        }
        double[] sorted = new double[recent.size()];
        int at = 0;
        for (double entry : recent) {
            sorted[at++] = entry;
        }
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        return sorted.length % 2 == 1
                ? sorted[middle]
                : (sorted[middle - 1] + sorted[middle]) / 2.0D;
    }

    public synchronized void reset() {
        recent.clear();
    }
}
