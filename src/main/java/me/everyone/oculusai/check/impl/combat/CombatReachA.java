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
import org.bukkit.util.BoundingBox;

/**
 * Enforces a server-side three-block melee limit against the victim's actual hitbox.
 * Cancellation is independent of violation buffers. It never accuses a player on
 * distance alone: latency can put a legitimate client hit outside the server limit.
 */
public final class CombatReachA extends PacketCheck {

    private static final double MAX_REACH_SQUARED = 3.0D * 3.0D;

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
                || !withinReach(attacker.getEyeLocation(), event.getEntity().getBoundingBox())) {
            event.setCancelled(true);
        }
    }

    static boolean withinReach(Location eye, BoundingBox box) {
        // Distance to the closest point of the AABB, not its center or a sphere.
        double dx = Math.max(box.getMinX() - eye.getX(), Math.max(0.0D, eye.getX() - box.getMaxX()));
        double dy = Math.max(box.getMinY() - eye.getY(), Math.max(0.0D, eye.getY() - box.getMaxY()));
        double dz = Math.max(box.getMinZ() - eye.getZ(), Math.max(0.0D, eye.getZ() - box.getMaxZ()));
        double distanceSquared = dx * dx + dy * dy + dz * dz;
        return Double.isFinite(distanceSquared) && distanceSquared <= MAX_REACH_SQUARED;
    }
}
