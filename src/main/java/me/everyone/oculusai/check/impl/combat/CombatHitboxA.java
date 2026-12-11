package me.everyone.oculusai.check.impl.combat;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.MeleeHitbox;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/**
 * CombatHitbox (A) — Sprint/latency-tolerant look-ray vs hitbox check.
 * Flags and cancels blatant hitbox-expanded or off-ray melee hits while allowing
 * normal sprint/strafe desync.
 */
public final class CombatHitboxA extends PacketCheck {

    private static final double MIN_SPRINT_SAFE_MARGIN = 0.34D;
    private static final double SPRINT_EXTRA_MARGIN = 0.14D;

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

    @Override
    public double defaultBufferThreshold() {
        return 3.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.65D;
    }

    @Override
    public int defaultMaxVl() {
        return 8;
    }

    public boolean allows(Location eye, BoundingBox target) {
        double margin = Math.max(MIN_SPRINT_SAFE_MARGIN, plugin.config().hitboxMargin());
        return !enabled() || testOnly() || MeleeHitbox.intersects(eye, target, margin);
    }

    public FlagContext checkHitbox(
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

        double margin = Math.max(MIN_SPRINT_SAFE_MARGIN, plugin.config().hitboxMargin());
        if (attacker.isSprinting() || victim.getVelocity().lengthSquared() > 0.008D) {
            margin += SPRINT_EXTRA_MARGIN;
        }
        int pingMs = 0;
        try {
            pingMs = Math.max(0, Math.min(350, attacker.getPing()));
        } catch (Throwable ignored) {
        }
        margin += Math.min(0.28D, pingMs * 0.0016D);
        margin = Math.min(MeleeHitbox.MAX_MARGIN, margin);

        Location eye = attacker.getEyeLocation();
        if (data.checkState().isMovementRecovering()) {
            return null;
        }
        if (!MeleeHitbox.intersects(eye, victim.getBoundingBox(), margin)
                && !intersectsRecentPlayerPosition(eye, victim, pingMs, margin)) {
            return flag(
                    data,
                    tracker,
                    1.0D,
                    String.format(Locale.US, "hitbox_miss target=%s margin=%.2f", victim.getName(), margin),
                    true,
                    false
            );
        }

        reward(data, tracker);
        return null;
    }

    private boolean intersectsRecentPlayerPosition(Location eye, Entity victim, int pingMs, double margin) {
        if (!(victim instanceof Player)) {
            return false;
        }
        long oldest = System.currentTimeMillis() - Math.min(250L, pingMs + 50L);
        for (var sample : plugin.tracker().recent(victim.getEntityId())) {
            if (sample.at() < oldest || !sample.worldId().equals(victim.getWorld().getUID())) {
                continue;
            }
            double halfWidth = sample.width() / 2.0D;
            BoundingBox box = new BoundingBox(sample.x() - halfWidth, sample.y(), sample.z() - halfWidth,
                    sample.x() + halfWidth, sample.y() + sample.height(), sample.z() + halfWidth);
            if (MeleeHitbox.intersects(eye, box, margin)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public FlagContext onPacket(Player player, PlayerData data, CheckState state,
                                PacketFrame frame, ViolationTracker tracker) {
        return null;
    }
}
