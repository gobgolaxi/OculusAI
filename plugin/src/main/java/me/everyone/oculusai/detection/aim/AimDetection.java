package me.everyone.oculusai.detection.aim;

import me.everyone.oculusai.detection.sample.RotationSample;
import me.everyone.oculusai.detection.sample.RotationWindowCodec;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

public final class AimDetection implements Service {

    private static final int RECORD_WINDOW_TICKS = 64;
    private static final long RECORD_STEP_TICKS = 32L;

    private final OculusAI plugin;
    private final AimVerdict verdict;
    private final Map<UUID, Object> inFlight = new ConcurrentHashMap<>();
    private final Map<UUID, Object> preparing = new ConcurrentHashMap<>();
    private TickLoop.Handle task;
    private TickLoop.Handle recordTask;
    private long tickStep;

    private volatile boolean mathEnabled = true;

    public AimDetection(OculusAI plugin) {
        this.plugin = plugin;
        this.verdict = new AimVerdict(plugin);
    }

    @Override
    public void enable() {
        task = plugin.ticks().every(2L, this::tick);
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
        preparing.clear();
    }

    public void forget(UUID uuid) {
        inFlight.remove(uuid);
        preparing.remove(uuid);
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
        long step = tickStep++;
        long baseCycles = Math.max(1L, plugin.config().windowTicks() / 4L);
        boolean baseDue = (step % baseCycles) == 0L;
        for (PlayerData data : plugin.data().all()) {
            boolean focused = plugin.mod() != null && plugin.mod().isFocused(data.uuid());
            if (!focused && !baseDue) {
                continue;
            }
            Player player = data.player();
            if (player == null || !player.isOnline()) {
                continue;
            }
            if (plugin.platform().folia()) {
                plugin.platform().onEntity(player, () -> tickPlayer(data, player));
            } else {
                tickPlayer(data, player);
            }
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
        if (!data.inCombat(config.combatMs())) {
            return;
        }
        boolean stale = data.aimSamplesStale(AimTiming.STALE_MS);
        if (stale) {
            data.setAimTimingUnstable(true);
            data.relaxAimBuffer(config.bufferLeak());
            markWaiting(data, "movement samples are stale");
            return;
        }
        List<RotationSample> samples = data.snapshotWindow(plugin.api().predictWindowTicks(config.windowTicks()));
        if (samples == null) {
            markWaiting(data, "collecting movement samples");
            return;
        }
        AimTiming timing = AimTiming.inspect(samples);
        // A short hitch at the hit spoils only this observation. Do not feed it into
        // recurrent state, reset previous evidence or restart warmup for minor jitter.
        if (timing.diagnosticOnly() && !timing.severe()) {
            markWaiting(data, "packet timing near hit");
            return;
        }
        boolean unstable = timing.severe();
        data.setAimTimingUnstable(unstable);
        if (unstable) {
            data.relaxAimBuffer(config.bufferLeak());
        }
        UUID combatId = unstable ? data.aimDiagnosticId() : data.beginAimCombat();
        UUID playerId = data.uuid();
        Object preparation = new Object();
        if (!plugin.api().reachable()) {
            data.analysisFailure("API not ready");
            return;
        }
        if (inFlight.containsKey(playerId)
                || preparing.putIfAbsent(playerId, preparation) != null) return;
        long queuedAt = System.nanoTime();
        // Offload feature extraction, codec serialization, and HTTP build to the single dedicated worker thread
        try {
            plugin.worker().execute(() -> {
                try {
                    if (!player.isOnline() || preparing.get(playerId) != preparation) return;
                    if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - queuedAt) > AimTiming.STALE_MS) {
                        data.analysisFailure("analysis worker queue delayed");
                        return;
                    }
                    AimWindow window = AimWindow.collect(data, config, samples, unstable);
                    if (window == null) {
                        markWaiting(data, "waiting for enough hits and aim movement");
                    } else {
                        if (unstable) markWaiting(data, "unstable packet timing");
                        predict(data, window, combatId, unstable);
                    }
                } finally {
                    preparing.remove(playerId, preparation);
                }
            });
        } catch (RuntimeException failure) {
            preparing.remove(playerId, preparation);
            throw failure;
        }
    }

    private void markWaiting(PlayerData data, String reason) {
        data.analysisWaiting(reason);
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
            if (player == null || !player.isOnline()) {
                continue;
            }
            if (plugin.platform().folia()) {
                plugin.platform().onEntity(player, () -> recordPlayer(data, player));
            } else {
                recordPlayer(data, player);
            }
        }
    }

    private void recordPlayer(PlayerData data, Player player) {
        if (!player.isOnline() || !data.recording()) {
            return;
        }
        Config config = plugin.config();
        if (!data.inCombat(config.combatMs()) || data.aimSamplesStale(AimTiming.STALE_MS)) {
            return;
        }
        List<RotationSample> samples = data.snapshotWindow(RECORD_WINDOW_TICKS);
        if (samples == null) {
            return;
        }
        plugin.worker().execute(() -> {
            if (!player.isOnline() || !data.recording()) {
                return;
            }
            // Keep labelled examples even when their timing makes them unsuitable for a verdict.
            boolean diagnostic = AimTiming.inspect(samples).diagnosticOnly();
            AimWindow window = AimWindow.collect(data, config, samples, diagnostic);
            if (window != null) {
                window.record(data);
            }
        });
    }

    private void predict(PlayerData data, AimWindow window, UUID combatId, boolean unstable) {
        int epoch = data.recordedEpoch();
        int row = -1;
        UUID playerId = data.uuid();
        Object request = new Object();
        if (!plugin.api().reachable() || inFlight.putIfAbsent(playerId, request) != null) {
            return;
        }

        try {
            boolean wantsTicks = plugin.api().predictWantsTicks() || plugin.testServer().devWantsTicks(playerId);
            plugin.api().predict(playerId, combatId, window.features(),
                    wantsTicks ? window.ticks() : null, wantsTicks ? RotationWindowCodec.CHANNELS.size() : 0, data::analysisFailure)

                    .orTimeout(Math.max(3000L, plugin.config().apiTimeoutMs() + 1000L), TimeUnit.MILLISECONDS)
                    .thenAccept(prediction -> {
                        if (prediction != null && !Double.isNaN(prediction.probability())) {
                            data.analysisFailure(null);
                            if (!unstable) data.analysisWaiting(null);
                            plugin.platform().onEntity(data.player(),
                                    () -> verdict.apply(data, combatId, prediction, window.scale(), epoch, row, unstable));
                        }
                    })
                    .whenComplete((ignored, failure) -> {
                        inFlight.remove(playerId, request);
                        if (failure != null) {
                            data.analysisFailure("request failed");
                            plugin.getLogger().log(java.util.logging.Level.WARNING,
                                    "Aim request failed; the next combat window will be retried", failure);
                        }
                    });
        } catch (RuntimeException failure) {
            inFlight.remove(playerId, request);
            data.analysisFailure("request could not start");
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Could not start aim request; the next combat window will be retried", failure);
        }
    }
}
