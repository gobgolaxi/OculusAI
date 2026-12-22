package me.everyone.oculusai.detection.aim;

import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.network.ApiClient;
import me.everyone.oculusai.player.PlayerData;

final class AimVerdict {

    private final OculusAI plugin;

    AimVerdict(OculusAI plugin) {
        this.plugin = plugin;
    }

    void apply(PlayerData data, UUID combatId, ApiClient.Prediction prediction, double scale,
               int epoch, int row, boolean unstable) {
        UUID current = unstable ? data.aimDiagnosticId() : data.aimCombatId();
        if (!combatId.equals(current) || !data.player().isOnline()
                || !plugin.api().acceptsModel(data.uuid(), prediction.modelId())) {
            return;
        }
        double probability = prediction.probability();
        if (unstable) {
            // Focused diagnostics are not evidence. In particular, do not overwrite
            // the last trustworthy probability consumed by mitigation and history.
            if (plugin.mod() != null) {
                plugin.mod().notifyFocusedAim(data, probability, true);
            }
            data.scoreRecorded(epoch, row, probability, data.buffer());
            return;
        }
        if (data.aimSamplesStale(AimTiming.STALE_MS)) {
            return;
        }
        if (data.useAimModel(prediction.modelId())) {
            plugin.alerts().reset(data.uuid(), "aim");
        }

        data.rawProbability(probability);
        double smoothed = data.smooth(probability);
        applyMonitorSplit(data, smoothed);
        // Cold-start confidence is not evidence until the warmup has completed.
        if (!data.observeAimWarmup(smoothed)) {
            if (plugin.sentinel() != null) {
                plugin.sentinel().recordAimProb(data.uuid(), probability);
            }
            if (probability < plugin.config().suspicion()) {
                data.recordScale(scale);
            }
            updateBuffer(data, smoothed);
        }
        if (plugin.mod() != null) {
            plugin.mod().notifyFocusedAim(data, probability, false);
        }

        data.scoreRecorded(epoch, row, probability, data.buffer());
    }

    private void updateBuffer(PlayerData data, double probability) {
        Config config = plugin.config();
        data.applyProbability(config.bufferMode(), probability, config.suspicion(), config.gain(), config.decay(),
                config.bufferLeak(), config.bufferMax(), config.bufferMaxStep());
        plugin.history().record(data);

        // Historical buffer alone must not punish a currently clean window.
        if (probability <= config.suspicion()) {
            plugin.alerts().reset(data.uuid(), "aim");
            return;
        }
        boolean alerted = plugin.checks().onPrediction(data);
        if (alerted && data.buffer() >= config.punishAt()) {
            plugin.punishments().handle(data);
        }
    }

    private static void applyMonitorSplit(PlayerData data, double neuralProb) {
        double p = Double.isFinite(neuralProb) ? Math.max(0.0D, Math.min(1.0D, neuralProb)) : 0.0D;
        double aimEv = data.aimEvidence();
        double hitsEv = data.hitsEvidence();
        double total = aimEv + hitsEv;

        double aimShown;
        double hitsShown;
        if (total < 0.04D) {
            // No strong local differentiation: split neural probability proportionally
            aimShown = p;
            hitsShown = p * 0.5D;
        } else if (hitsEv > aimEv + 0.10D) {
            // Hit/crit-driven detection: primary neural score goes to Hits, residual to AIM
            hitsShown = p;
            aimShown = p * (aimEv / total);
        } else if (aimEv > hitsEv + 0.10D) {
            // Rotation/aim-driven detection: primary neural score goes to AIM, residual to Hits
            aimShown = p;
            hitsShown = p * (hitsEv / total);
        } else {
            aimShown = p * Math.min(1.0D, 0.5D + 0.5D * (aimEv / total));
            hitsShown = p * Math.min(1.0D, 0.5D + 0.5D * (hitsEv / total));
        }
        data.aimDisplayProbability(Math.max(0.0D, Math.min(1.0D, aimShown)));
        data.hitsProbability(Math.max(0.0D, Math.min(1.0D, hitsShown)));
    }
}
