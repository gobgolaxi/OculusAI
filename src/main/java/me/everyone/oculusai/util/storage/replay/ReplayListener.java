package me.everyone.oculusai.util.storage.replay;

import me.everyone.oculusai.OculusAI;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

final class ReplayListener implements Listener {

    private final OculusAI plugin;

    ReplayListener(OculusAI plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        Entity victim = event.getEntity();
        ReplayFrame.Hit hit = new ReplayFrame.Hit(damager.getEntityId(), victim.getEntityId(),
                crit(damager), event.getFinalDamage());

        if (damager instanceof Player attacker) {
            plugin.replays().note(attacker.getUniqueId(), hit);
        }
        if (victim instanceof Player hurt) {
            plugin.replays().note(hurt.getUniqueId(), hit);
        }
    }

    private boolean crit(Entity damager) {
        return damager instanceof Player player
                && player.getFallDistance() > 0.0F
                && !player.isOnGround()
                && !player.isSprinting();
    }
}
