package me.everyone.oculusai.detection;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.TickLoop;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

public final class AimDetection implements Service {

    private final OculusAI plugin;
    private final AimVerdict verdict;
    private final Map<UUID, Boolean> inFlight = new ConcurrentHashMap<>();
    private TickLoop.Handle task;

    // Controls the displayed score only.
    private volatile boolean mathEnabled = true;

    public AimDetection(OculusAI plugin) {
        this.plugin = plugin;
        this.verdict = new AimVerdict(plugin);
    }

    @Override
    public void enable() {
        long period = Math.max(2, plugin.config().windowTicks() / 2);
        task = plugin.ticks().every(period, this::tick);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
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
        // Combat can continue while individual windows are rejected.
        if (config.checkAimResetAfterCombat()
                && data.aimCombatId() != null
                && data.idle(quiet)
                && !data.inCombat(quiet)) {
            data.resetBuffer();
            plugin.alerts().reset(data.uuid(), "aim");
        }
        if (plugin.bypass().isBypassed(player) || plugin.api().excluded(player)) {
            return;
        }
        AimWindow window = AimWindow.collect(data, config);
        if (window != null) {
            predict(data, window);
        }
    }

    private void predict(PlayerData data, AimWindow window) {
        // Keep captures even when inference is unavailable.
        int epoch = data.recordedEpoch();
        int row = window.record(data);
        UUID playerId = data.uuid();
        if (!plugin.api().reachable() || inFlight.putIfAbsent(playerId, Boolean.TRUE) != null) {
            return;
        }

        boolean wantsTicks = plugin.api().predictWantsTicks() || plugin.testServer().devWantsTicks(playerId);
        UUID combatId = data.beginAimCombat();
        plugin.api().predict(playerId, combatId, window.features(),
                wantsTicks ? window.ticks() : null, wantsTicks ? RotationWindowCodec.CHANNELS.size() : 0)
                .thenAccept(prediction -> {
                    if (prediction != null && !Double.isNaN(prediction.probability())) {
                        plugin.platform().onEntity(data.player(),
                                () -> verdict.apply(data, combatId, prediction, window.scale(), epoch, row));
                    }
                })
                .whenComplete((ignored, failure) -> inFlight.remove(playerId));
    }
}
