package me.everyone.oculusai.detection.crystal;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.storage.HistoryStore.Metric;
import org.bukkit.entity.Player;

public final class CrystalDetection implements Service {

    private final OculusAI plugin;
    private final Map<UUID, Object> inFlight = new ConcurrentHashMap<>();
    private TickLoop.Handle task;

    public CrystalDetection(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        task = plugin.ticks().every(20L, this::attach);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (PlayerData data : plugin.data().all()) {
            data.crystal().sink(null);
        }
        inFlight.clear();
    }

    private boolean active() {
        return plugin.config().analysisEnabled()
                && plugin.api().reachable()
                && plugin.api().crystalModel();
    }

    private void attach() {
        boolean active = active();
        for (PlayerData data : plugin.data().all()) {
            CrystalTimeline timeline = data.crystal();
            if (active && !timeline.predicting()) {
                timeline.sink((columns, ticks) -> submit(data, columns, ticks));
            } else if (!active && timeline.predicting()) {
                timeline.sink(null);
            }
        }
    }

    private void submit(PlayerData data, double[] columns, double[] ticks) {
        Object request = new Object();
        if (inFlight.putIfAbsent(data.uuid(), request) != null) {
            return;
        }
        try {
            Map<String, Double> features = new LinkedHashMap<>();
            for (int i = 0; i < CrystalSchema.COLUMNS.size(); i++) {
                features.put(CrystalSchema.COLUMNS.get(i), columns[i]);
            }
            plugin.api().predictCrystal(data.uuid(), features, ticks, CrystalSchema.TICK_CHANNELS.size())
                    .thenAccept(probability -> {
                        if (probability == null || Double.isNaN(probability)) {
                            return;
                        }
                        plugin.platform().onEntity(data.player(), () -> accept(data, probability));
                    })
                    .whenComplete((ignored, failure) -> {
                        inFlight.remove(data.uuid(), request);
                        if (failure != null) {
                            plugin.getLogger().log(java.util.logging.Level.WARNING,
                                    "Crystal request failed; next window will be retried", failure);
                        }
                    });
        } catch (RuntimeException failure) {
            inFlight.remove(data.uuid(), request);
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Could not start crystal request; next window will be retried", failure);
        }
    }

    private void accept(PlayerData data, double probability) {
        Player player = data.player();
        if (player == null || !player.isOnline() || plugin.bypass().isBypassed(player)
                || plugin.api().excluded(player)) {
            return;
        }
        data.crystal().applyProbability(probability,
                plugin.config().suspicion(),
                plugin.config().gain(),
                plugin.config().decay(),
                plugin.config().bufferLeak(),
                plugin.config().bufferMax(),
                plugin.config().bufferMaxStep());
        plugin.history().recordScore(data, Metric.CRYSTAL, probability);
        boolean alerted = plugin.checks().onCrystalPrediction(data);
        if (alerted) {
            plugin.mitigation().armCrystalTroll(data.uuid());
        }
        if (alerted && data.crystal().buffer() >= plugin.config().punishAt()) {
            plugin.punishments().handle(data);
        }
    }
}
