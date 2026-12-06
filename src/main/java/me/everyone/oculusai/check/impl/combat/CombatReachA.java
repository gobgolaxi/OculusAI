package me.everyone.oculusai.check.impl.combat;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.MeleeReach;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

/**
 * CombatReach (A) — Latency-aware melee reach validation.
 * Allows sprint + network interpolation slack so legitimate sprint hits register cleanly,
 * while flagging and cancelling blatant reach violations.
 */
public final class CombatReachA extends PacketCheck {

    private static final double BASE_REACH = 3.40D;
    private static final double SPRINT_SLACK = 0.15D;
    private static final double MAX_PING_SLACK = 0.35D;

    public CombatReachA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatReach", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.5D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.45D;
    }

    @Override
    public int defaultMaxVl() {
        return 8;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        return null;
    }

    public FlagContext checkReach(
            Player attacker,
            PlayerData data,
            Entity victim,
            ViolationTracker tracker
    ) {
        if (attacker == null || victim == null || attacker.equals(victim)
                || attacker.getGameMode() == GameMode.CREATIVE) {
            return null;
        }
        if (!attacker.getWorld().equals(victim.getWorld())) {
            return null;
        }

        double dist = MeleeReach.distance(attacker.getEyeLocation(), victim.getBoundingBox());
        if (!Double.isFinite(dist)) {
            return null;
        }

        int pingMs = safePing(attacker);
        double limit = BASE_REACH
                + (attacker.isSprinting() ? SPRINT_SLACK : 0.0D)
                + Math.min(MAX_PING_SLACK, Math.max(0, pingMs) * 0.0025D);

        if (dist > limit) {
            double excess = dist - limit;
            double gain = excess > 0.45D ? 1.5D : 1.0D;
            return flag(
                    data,
                    tracker,
                    gain,
                    String.format(Locale.US, "reach=%.2f limit=%.2f ping=%dms", dist, limit, pingMs),
                    true,
                    false
            );
        }

        reward(data, tracker);
        return null;
    }

    public void enforce(EntityDamageByEntityEvent event) {
        if (event.getCause() != DamageCause.ENTITY_ATTACK
                && event.getCause() != DamageCause.ENTITY_SWEEP_ATTACK) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker) || attacker.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        double limit = BASE_REACH + (attacker.isSprinting() ? SPRINT_SLACK : 0.0D)
                + Math.min(MAX_PING_SLACK, Math.max(0, safePing(attacker)) * 0.0025D);
        if (!attacker.getWorld().equals(event.getEntity().getWorld())
                || !MeleeReach.withinReach(attacker.getEyeLocation(), event.getEntity().getBoundingBox(), limit)) {
            event.setCancelled(true);
        }
    }

    private static int safePing(Player player) {
        try {
            return player.getPing();
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
