package me.everyone.oculusai.player;

import java.util.ArrayList;
import java.util.List;

/** Thread-safe dataset recording buffers extracted from PlayerData. */
public final class PlayerRecordingState {

    private volatile boolean recording;
    private volatile String label;
    private final List<double[]> samples = new ArrayList<>();
    private final List<double[]> ticks = new ArrayList<>();
    private final List<double[]> context = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private volatile int epoch;

    public void setRecording(boolean value, String recordingLabel) {
        this.recording = value;
        this.label = value ? recordingLabel : null;
        if (!value) {
            return;
        }
        synchronized (samples) {
            samples.clear();
            ticks.clear();
            context.clear();
            names.clear();
        }
    }

    public boolean recording() {
        return recording;
    }

    public String label() {
        return label;
    }

    public int record(List<String> featureNames, double[] values, double[] tickWindow,
                      double probability, double buffer) {
        synchronized (samples) {
            if (names.isEmpty()) {
                names.addAll(featureNames);
            }
            samples.add(values);
            ticks.add(tickWindow == null ? new double[0] : tickWindow);
            context.add(new double[]{probability, buffer});
            return samples.size() - 1;
        }
    }

    public List<double[]> ticks() {
        synchronized (samples) {
            return new ArrayList<>(ticks);
        }
    }

    public int epoch() {
        return epoch;
    }

    public void score(int expectedEpoch, int index, double probability, double buffer) {
        if (index < 0) {
            return;
        }
        synchronized (samples) {
            if (expectedEpoch != epoch || index >= context.size()) {
                return;
            }
            context.set(index, new double[]{probability, buffer});
        }
    }

    public List<double[]> context() {
        synchronized (samples) {
            return List.copyOf(context);
        }
    }

    public List<double[]> samples() {
        synchronized (samples) {
            return List.copyOf(samples);
        }
    }

    public List<String> featureNames() {
        synchronized (samples) {
            return List.copyOf(names);
        }
    }

    public int count() {
        synchronized (samples) {
            return samples.size();
        }
    }

    public void clear() {
        synchronized (samples) {
            samples.clear();
            ticks.clear();
            context.clear();
            names.clear();
            epoch++;
        }
    }
}
