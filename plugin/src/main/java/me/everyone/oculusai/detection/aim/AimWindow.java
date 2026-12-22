package me.everyone.oculusai.detection.aim;

import me.everyone.oculusai.detection.feature.CritTiming;
import me.everyone.oculusai.detection.feature.FeatureExtractor;
import me.everyone.oculusai.detection.feature.FeatureSchemas;
import me.everyone.oculusai.detection.feature.FeatureVector;
import me.everyone.oculusai.detection.sample.RotationSample;
import me.everyone.oculusai.detection.sample.RotationWindowCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.player.PlayerData;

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
                && me.everyone.oculusai.storage.DatasetStore.isTriggerCaptureMode();
        if (!lowRotationOk && (rotation < config.minRotation() || attackLinkedRotation(window) < config.minAttackRotation())) {
            return null;
        }
        if (!unstable && vector.quantaPerTick() > 0) {
            data.sampleSensitivity(scale / vector.quantaPerTick(), vector.quantumError());
        }
        if (!unstable) {
            double aimEv = computeAimEvidence(window, features);
            double hitsEv = computeHitsEvidence(window, features, data);
            data.combatEvidence(aimEv, hitsEv);
        }
        return new AimWindow(features, RotationWindowCodec.encode(window), scale);
    }

    static double computeAimEvidence(List<RotationSample> window, Map<String, Double> features) {
        int gcdCount = 0;
        double gcdSum = 0.0D;
        int tightTracking = 0;
        int targetTicks = 0;
        for (RotationSample s : window) {
            if (s.targetId() >= 0) {
                targetTicks++;
                if (Double.isFinite(s.gcdResidual()) && s.gcdResidual() >= 0.0D) {
                    gcdSum += s.gcdResidual();
                    gcdCount++;
                }
                if (Double.isFinite(s.targetEdgeAngle()) && s.targetEdgeAngle() <= 1.2D) {
                    tightTracking++;
                }
            }
        }
        double gcdMean = gcdCount >= 3 ? (gcdSum / gcdCount) : 0.0D;
        double gcdAnomaly = clamp01((gcdMean - 0.08D) / 0.25D);
        double quantumErr = clamp01((features.getOrDefault("quantum_error", 0.0D) - 0.12D) / 0.28D);
        double snapRatio = clamp01((features.getOrDefault("snap_ratio", 0.0D) - 0.35D) / 0.40D);
        double smoothness = features.getOrDefault("smoothness", 0.0D);
        double roboticSmooth = Double.isFinite(smoothness)
                ? clamp01((smoothness - 0.85D) / 0.15D)
                : 0.0D;
        double lockRatio = targetTicks >= 4 ? (double) tightTracking / targetTicks : 0.0D;
        double lockSignal = clamp01((lockRatio - 0.72D) / 0.25D);

        return clamp01(
                0.38D * Math.max(gcdAnomaly, quantumErr)
                        + 0.28D * snapRatio
                        + 0.20D * roboticSmooth
                        + 0.22D * lockSignal
        );
    }

    static double computeHitsEvidence(List<RotationSample> window,
                                      Map<String, Double> features,
                                      PlayerData data) {
        // Pure hit/crit timing & combat-check evidence (zero crosshair/aim geometry)
        int attacks = 0;
        int emptySwings = 0;
        for (int i = 0; i < window.size(); i++) {
            RotationSample s = window.get(i);
            if (s.attacked()) {
                attacks++;
            } else if (s.swungEmpty()) {
                emptySwings++;
            }
        }

        // Robotic hit cadence (very low interval variance over 4+ attacks)
        double hitStd = features.getOrDefault("hit_interval_std", Double.NaN);
        double cadenceSignal = (attacks >= 4 && Double.isFinite(hitStd) && hitStd > 0.0D)
                ? clamp01((1.2D - hitStd) / 1.2D)
                : 0.0D;

        // Zero-miss sustained clicking only counts when combined with robotic cadence
        double hitNoMiss = (attacks >= 4 && (attacks + emptySwings) > 0)
                ? (double) attacks / (attacks + emptySwings)
                : 0.0D;
        double triggerScore = clamp01(
                0.65D * cadenceSignal
                        + 0.35D * cadenceSignal * clamp01((hitNoMiss - 0.90D) / 0.10D)
        );

        // Pure crit-timing anomalies
        double critImpossible = clamp01(features.getOrDefault("crit_impossible_ratio", 0.0D));
        double critQuantum = clamp01((features.getOrDefault("crit_fall_quantum_error", 0.0D) - 0.08D) * 4.0D);
        double critStreak = clamp01((features.getOrDefault("crit_streak_share", 0.0D) - 0.85D) / 0.15D);
        double critScore = clamp01(0.65D * critImpossible + 0.25D * critQuantum + 0.15D * critStreak);

        double localScore = clamp01(Math.max(triggerScore, critScore) + 0.15D * Math.min(triggerScore, critScore));

        var sentinel = data.sentinelVerdict();
        if (sentinel != null && Double.isFinite(sentinel.probability())
                && (System.currentTimeMillis() - sentinel.updatedAtMs()) <= 60_000L) {
            localScore = Math.max(localScore, clamp01(sentinel.probability()));
        }
        return localScore;
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v) || v <= 0.0D) {
            return 0.0D;
        }
        return Math.min(1.0D, v);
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
