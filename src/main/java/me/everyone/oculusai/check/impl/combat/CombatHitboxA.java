package me.everyone.oculusai.check.impl.combat;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.MeleeHitbox;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/** Cancels missed look rays without assigning cheating violations from latency-sensitive geometry. */
public final class CombatHitboxA extends PacketCheck {
    public CombatHitboxA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatHitbox", "A");
    }

    @Override
    public String enabledPath() {
        return "checks.hitbox.enabled";
    }

    @Override
    public boolean testOnly() {
        return plugin.config().checkHitboxTestOnly();
    }

    public boolean allows(Location eye, BoundingBox target) {
        return !enabled() || testOnly() || MeleeHitbox.intersects(eye, target, plugin.config().hitboxMargin());
    }

    @Override
    public FlagContext onPacket(Player player, PlayerData data, CheckState state,
                                PacketFrame frame, ViolationTracker tracker) {
        // Use the real target hitbox at damage time; packet snapshots are not synchronized.
        return null;
    }
}
