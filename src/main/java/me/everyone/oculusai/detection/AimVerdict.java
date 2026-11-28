package me.everyone.oculusai.detection;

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

    void apply(PlayerData data, UUID combatId, ApiClient.Prediction prediction, double scale, int epoch, int row) {
        if (!combatId.equals(data.aimCombatId()) || !data.player().isOnline()
                || !plugin.api().acceptsModel(data.uuid(), prediction.modelId())) {
            return;
        }
        if (data.useAimModel(prediction.modelId())) {
            plugin.alerts().reset(data.uuid(), "aim");
        }

        double probability = prediction.probability();
        data.rawProbability(probability);
        double smoothed = data.smooth(probability);
        if (data.warmingAim()) {
            data.observeAimProbability(smoothed);
        } else {
            if (probability < plugin.config().suspicion()) {
                data.recordScale(scale);
            }
            updateBuffer(data, smoothed);
        }

        // A recording stores the raw score and the buffer after this window.
        data.scoreRecorded(epoch, row, probability, data.buffer());
    }

    private void updateBuffer(PlayerData data, double probability) {
        Config config = plugin.config();
        data.applyProbability(probability, config.suspicion(), config.gain(), config.decay(),
                config.bufferLeak(), config.bufferMax(), config.bufferMaxStep());
        plugin.history().record(data);
        plugin.journal().record(data);

        boolean alerted = plugin.checks().onPrediction(data);
        if (alerted && data.buffer() >= config.punishAt()) {
            plugin.punishments().handle(data);
        }
    }
}
