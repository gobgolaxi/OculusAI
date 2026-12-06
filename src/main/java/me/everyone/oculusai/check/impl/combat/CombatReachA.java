package me.everyone.oculusai.check.impl.combat;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import me.everyone.oculusai.util.player.MeleeReach;

/**
 * Enforces a server-side three-block melee limit against the victim's actual hitbox.
 * Cancellation is independent of violation buffers. It never accuses a player on
 * distance alone: latency can put a legitimate client hit outside the server limit.
 */
public final class CombatReachA extends PacketCheck {

    public CombatReachA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatReach", "A");
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        // Packet snapshots mix different ticks and cannot establish exact distance.
        // Validate at the damage event, where the actual target and pose are available.
        return null;
    }

    public void enforce(EntityDamageByEntityEvent event) {
        if (event.getCause() != DamageCause.ENTITY_ATTACK
                && event.getCause() != DamageCause.ENTITY_SWEEP_ATTACK) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (!attacker.getWorld().equals(event.getEntity().getWorld())
                || !MeleeReach.withinReach(attacker.getEyeLocation(), event.getEntity().getBoundingBox())) {
            event.setCancelled(true);
        }
    }

}
