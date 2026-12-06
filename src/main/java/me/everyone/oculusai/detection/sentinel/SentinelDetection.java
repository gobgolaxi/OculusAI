package me.everyone.oculusai.detection.sentinel;

import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * Periodically snapshots Oculus Sentinel meta-features (every 5s) for recording
 * and queries /predict/sentinel when a Sentinel model is active on the service.
 */
public final class SentinelDetection implements Service {

    private static final long SAMPLE_PERIOD_TICKS = 20L * 5L;

    private final OculusAI plugin;
    private TickLoop.Handle task;

    public SentinelDetection(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        task = plugin.ticks().every(SAMPLE_PERIOD_TICKS, this::tick);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    private void tick() {
        if (!plugin.config().analysisEnabled()) {
            return;
        }
        boolean modelReady = plugin.api().sentinelModel() && plugin.api().reachable();
        for (PlayerData data : plugin.data().all()) {
            Player player = data.player();
            if (player == null || !player.isOnline()) {
                continue;
            }
            SentinelTracker tracker = data.sentinel();
            tracker.samplePing(player.getPing());

            boolean isRecording = tracker.recording();
            double[] row = tracker.captureWindow(data, isRecording);

            // Query Sentinel ML only when model is active and player has non-bypassed activity
            if (modelReady && !plugin.bypass().isBypassed(player)) {
                double total120 = row[12];
                double aimCur = row[17];
                if (total120 > 0.0D || aimCur > 0.35D || tracker.windowsEvaluated() < SentinelSchema.MIN_VERDICT_WINDOWS) {
                    Map<String, Double> features = SentinelTracker.toFeatureMap(row);
                    plugin.api().predictSentinel(data.uuid(), features).thenAccept(prob -> {
                        if (prob != null && !Double.isNaN(prob)) {
                            tracker.recordVerdict(prob);
                        }
                    });
                }
            }
        }
    }
}
