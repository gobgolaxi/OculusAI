package me.everyone.oculusai.check;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/**
 * Silent combat damage mitigation driven by a player's suspicion buffer.
 * Scales outgoing damage down smoothly once buffer crosses mitigation.start-at
 * and optionally drops hits silently above mitigation.cancel-at.
 */
public final class Mitigation implements Service, Listener {

    private final OculusAI plugin;
    private final Map<UUID, AtomicInteger> reducedHits = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> cancelledHits = new ConcurrentHashMap<>();

    public Mitigation(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(this);
        reducedHits.clear();
        cancelledHits.clear();
    }

    public void forget(UUID uuid) {
        if (uuid != null) {
            reducedHits.remove(uuid);
            cancelledHits.remove(uuid);
        }
    }

    public int reducedHits(UUID uuid) {
        AtomicInteger counter = uuid == null ? null : reducedHits.get(uuid);
        return counter == null ? 0 : counter.get();
    }

    public int cancelledHits(UUID uuid) {
        AtomicInteger counter = uuid == null ? null : cancelledHits.get(uuid);
        return counter == null ? 0 : counter.get();
    }

    public double multiplierFor(PlayerData data) {
        Config cfg = plugin.config();
        if (data == null || !cfg.mitigationEnabled()) {
            return 1.0D;
        }
        return multiplier(data.buffer(), cfg.mitigationStartAt(),
                cfg.mitigationFullAt(), cfg.mitigationMinMultiplier());
    }

    public static double multiplier(double buffer, double startAt, double fullAt, double minMultiplier) {
        if (!Double.isFinite(buffer) || buffer <= startAt) {
            return 1.0D;
        }
        double floor = Math.max(0.0D, Math.min(1.0D, minMultiplier));
        if (fullAt <= startAt || buffer >= fullAt) {
            return floor;
        }
        double progress = (buffer - startAt) / (fullAt - startAt);
        return 1.0D - progress * (1.0D - floor);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Config cfg = plugin.config();
        if (!cfg.mitigationEnabled() || !cfg.analysisEnabled()) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (cfg.mitigationOnlyPlayers() && !(event.getEntity() instanceof Player)) {
            return;
        }
        if (plugin.bypass().isBypassed(attacker)) {
            return;
        }
        PlayerData data = plugin.data().get(attacker);
        if (data == null) {
            return;
        }
        if (data.recording()) {
            return;
        }

        if (data.bufferFalling()) {
            return;
        }

        double buffer = data.buffer();
        double prob = data.probability();
        double cancelChance = cfg.mitigationCancelChance();
        boolean overBuffer = buffer >= cfg.mitigationCancelAt();
        boolean overProb = data.bufferRising()
                && cfg.mitigationCancelProb() > 0.0D
                && Double.isFinite(prob) && prob >= cfg.mitigationCancelProb();
        if (cancelChance > 0.0D && (overBuffer || overProb)
                && (cancelChance >= 1.0D || ThreadLocalRandom.current().nextDouble() < cancelChance)) {
            event.setCancelled(true);
            cancelledHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
            return;
        }

        if (buffer <= cfg.mitigationStartAt()) {
            return;
        }

        double scale = multiplier(buffer, cfg.mitigationStartAt(),
                cfg.mitigationFullAt(), cfg.mitigationMinMultiplier());
        if (scale < 0.999D) {
            event.setDamage(event.getDamage() * scale);
            reducedHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
        }
    }
}
