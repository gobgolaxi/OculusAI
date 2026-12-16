package me.everyone.oculusai.detection;

import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.config.Config;
import me.everyone.oculusai.util.network.ApiClient;
import me.everyone.oculusai.util.player.PlayerData;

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
        data.applyProbability(probability, config.suspicion(), config.gain(), config.decay(),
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
}
