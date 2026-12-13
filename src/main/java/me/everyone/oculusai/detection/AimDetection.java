package me.everyone.oculusai.detection;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.config.Config;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

public final class AimDetection implements Service {

    private static final int RECORD_WINDOW_TICKS = 64;
    private static final long RECORD_STEP_TICKS = 32L;

    private final OculusAI plugin;
    private final AimVerdict verdict;
    private final Map<UUID, Boolean> inFlight = new ConcurrentHashMap<>();
    private TickLoop.Handle task;
    private TickLoop.Handle recordTask;

    private volatile boolean mathEnabled = true;

    public AimDetection(OculusAI plugin) {
        this.plugin = plugin;
        this.verdict = new AimVerdict(plugin);
    }

    @Override
    public void enable() {
        long period = Math.max(2, plugin.config().windowTicks() / 2);
        task = plugin.ticks().every(period, this::tick);
        recordTask = plugin.ticks().every(RECORD_STEP_TICKS, this::tickRecord);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (recordTask != null) {
            recordTask.cancel();
            recordTask = null;
        }
        inFlight.clear();
    }

    public void forget(UUID uuid) {
        inFlight.remove(uuid);
    }

    public boolean mathEnabled() {
        return mathEnabled;
    }

    public boolean toggleMath() {
        mathEnabled = !mathEnabled;
        return mathEnabled;
    }

    private void tick() {
        if (!plugin.config().analysisEnabled()) {
            return;
        }
        for (PlayerData data : plugin.data().all()) {
            Player player = data.player();
            plugin.platform().onEntity(player, () -> tickPlayer(data, player));
        }
    }

    private void tickPlayer(PlayerData data, Player player) {
        if (!player.isOnline()) {
            return;
        }

        Config config = plugin.config();
        long quiet = config.checkAimResetAfterMs();
        if (config.checkAimResetAfterCombat()
                && (data.aimCombatId() != null || data.aimTimingUnstable())
                && data.idle(quiet)
                && !data.inCombat(quiet)) {
            data.resetBuffer();
            plugin.alerts().reset(data.uuid(), "aim");
        }
        if (plugin.bypass().isBypassed(player) || plugin.api().excluded(player)) {
            return;
        }
        List<RotationSample> samples = data.snapshotWindow(config.windowTicks());
        if (samples == null || !data.inCombat(config.combatMs())) {
            return;
        }
        boolean stale = data.aimSamplesStale(AimTiming.STALE_MS);
        boolean unstable = stale || AimTiming.unstable(samples);
        data.setAimTimingUnstable(unstable);
        if (unstable) {
            data.relaxAimBuffer(config.bufferLeak());
        }
        if (stale) {
            return;
        }
        AimWindow window = AimWindow.collect(data, config, samples, unstable);
        if (window != null) {
            predict(data, window, unstable);
        }
    }

    private void tickRecord() {
        if (!plugin.config().analysisEnabled()) {
            return;
        }
        for (PlayerData data : plugin.data().all()) {
            if (!data.recording()) {
                continue;
            }
            Player player = data.player();
            plugin.platform().onEntity(player, () -> recordPlayer(data, player));
        }
    }

    private void recordPlayer(PlayerData data, Player player) {
        if (!player.isOnline() || !data.recording()) {
            return;
        }
        Config config = plugin.config();
        List<RotationSample> samples = data.snapshotWindow(RECORD_WINDOW_TICKS);
        if (samples == null || !data.inCombat(config.combatMs())) {
            return;
        }
        boolean stale = data.aimSamplesStale(AimTiming.STALE_MS);
        if (stale) {
            return;
        }
        boolean unstable = AimTiming.unstable(samples);
        AimWindow window = AimWindow.collect(data, config, samples, unstable);
        if (window != null) {
            window.record(data);
        }
    }

    private void predict(PlayerData data, AimWindow window, boolean unstable) {
        int epoch = data.recordedEpoch();
        int row = -1;
        UUID playerId = data.uuid();
        if (!plugin.api().reachable() || inFlight.putIfAbsent(playerId, Boolean.TRUE) != null) {
            return;
        }

        try {
            boolean wantsTicks = plugin.api().predictWantsTicks() || plugin.testServer().devWantsTicks(playerId);
            UUID combatId = unstable ? data.aimDiagnosticId() : data.beginAimCombat();
            plugin.api().predict(playerId, combatId, window.features(),
                    wantsTicks ? window.ticks() : null, wantsTicks ? RotationWindowCodec.CHANNELS.size() : 0)

                    .orTimeout(Math.max(3000L, plugin.config().apiTimeoutMs() + 1000L), TimeUnit.MILLISECONDS)
                    .thenAccept(prediction -> {
                        if (prediction != null && !Double.isNaN(prediction.probability())) {
                            plugin.platform().onEntity(data.player(),
                                    () -> verdict.apply(data, combatId, prediction, window.scale(), epoch, row, unstable));
                        }
                    })
                    .whenComplete((ignored, failure) -> {
                        inFlight.remove(playerId);
                        if (failure != null) {
                            plugin.getLogger().log(java.util.logging.Level.WARNING,
                                    "Aim request failed; the next combat window will be retried", failure);
                        }
                    });
        } catch (RuntimeException failure) {
            inFlight.remove(playerId);
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Could not start aim request; the next combat window will be retried", failure);
        }
    }
}
