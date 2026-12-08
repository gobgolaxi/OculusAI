package me.everyone.oculusai.detection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.util.config.Config;
import me.everyone.oculusai.util.player.PlayerData;

record AimWindow(Map<String, Double> features, double[] ticks, double scale) {

    static AimWindow collect(PlayerData data, Config config, List<RotationSample> window, boolean unstable) {
        int attacks = 0;
        double rotation = 0.0D;
        for (int i = 0; i < window.size(); i++) {
            if (window.get(i).attacked()) {
                attacks++;
            }
            if (i > 0) {
                rotation += Math.abs(FeatureExtractor.wrapDegrees(
                        window.get(i).yaw() - window.get(i - 1).yaw()));
            }
        }
        if (attacks < config.minAttacks()) {
            return null;
        }

        double scale = FeatureExtractor.scaleOf(window);
        FeatureVector vector = FeatureExtractor.extract(window, data.baselineScale());
        if (vector == null) {
            return null;
        }

        Map<String, Double> features = vector.toMap();
        if (!unstable) {
            data.running().add(aimValues(features));
        }
        features.putAll(CritTiming.of(data.attackHistory()).toMap(FeatureExtractor.critRate(window)));
        features.putAll(data.running().toMap());

        boolean lowRotationOk = data.recording()
                && me.everyone.oculusai.util.storage.DatasetStore.isTriggerCaptureMode();
        if (!lowRotationOk && (rotation < config.minRotation() || attackLinkedRotation(window) < config.minAttackRotation())) {
            return null;
        }
        if (!unstable && vector.quantaPerTick() > 0) {
            data.sampleSensitivity(scale / vector.quantaPerTick(), vector.quantumError());
        }
        return new AimWindow(features, RotationWindowCodec.encode(window), scale);
    }

    int record(PlayerData data) {
        if (!data.recording()) {
            return -1;
        }
        double[] values = new double[features.size()];
        int index = 0;
        for (double value : features.values()) {
            values[index++] = value;
        }
        return data.record(new ArrayList<>(features.keySet()), values, ticks);
    }

    static double attackLinkedRotation(List<RotationSample> window) {
        double total = 0.0D;
        for (int i = 1; i < window.size(); i++) {
            RotationSample previous = window.get(i - 1);
            RotationSample current = window.get(i);
            boolean nearAttack = previous.attacked() || current.attacked()
                    || (i + 1 < window.size() && window.get(i + 1).attacked());
            if (!nearAttack) {
                continue;
            }
            double yaw = Math.abs(FeatureExtractor.wrapDegrees(current.yaw() - previous.yaw()));
            double pitch = Math.abs(current.pitch() - previous.pitch());
            total += Math.hypot(yaw, pitch);
        }
        return total;
    }

    private static double[] aimValues(Map<String, Double> features) {
        double[] values = new double[FeatureSchemas.AIM.length];
        for (int i = 0; i < values.length; i++) {
            values[i] = features.getOrDefault(FeatureSchemas.AIM[i], 0.0D);
        }
        return values;
    }
}
