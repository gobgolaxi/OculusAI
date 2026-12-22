package me.everyone.oculusai.check.impl.player;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.world.EnvironmentSnapshot;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;

/** Optional timing checks for servers using vanilla item rules. */
public final class ItemDelayA extends PacketCheck {

    public ItemDelayA(OculusAI plugin) {
        super(plugin, CheckCategory.PLAYER, "ItemDelay", "A");
    }

    @Override
    public boolean defaultEnabled() {
        return false;
    }

    @Override
    public double defaultBufferThreshold() {
        return 2.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.35D;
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
        if (!frame.isMovement() || !frame.hasPosition() || state.isExemptMovement() || state.isMovementRecovering()) {
            return null;
        }
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR
                || player.isFlying() || player.isGliding() || player.isInsideVehicle()) {
            return null;
        }

        // Detect jump takeoff: was on ground, now ascending with jump-like impulse
        double dy = state.deltaY();
        if (state.lastOnGround() && !state.onGround() && dy >= 0.35D) {
            EnvironmentSnapshot env = state.environment();
            if (env.inWater() || env.inLava() || env.onClimbable() || env.nearStairsOrSlab() || env.inWebOrSlowBlock()) {
                return null;
            }
            long now = System.currentTimeMillis();
            long prevMs = state.lastJumpTakeoffMs();
            long prevTick = state.lastJumpTakeoffTick();
            state.recordJumpTakeoff(now, frame.serverTick());

            if (prevMs > 0L) {
                long elapsedMs = now - prevMs;
                long tickDelta = frame.serverTick() - prevTick;
                boolean underCeiling = env.underCeiling() || state.ceilingTicks() > 0;
                if (!underCeiling && (elapsedMs >= 0L && elapsedMs < 380L && tickDelta > 0L && tickDelta < 8L)) {
                    return flag(
                            data,
                            tracker,
                            1.0D,
                            String.format(Locale.US, "jump_delay_open dt=%dms ticks=%d", elapsedMs, tickDelta),
                            false,
                            true
                    );
                }
            }
            reward(data, tracker);
        }
        return null;
    }

    public FlagContext checkConsume(
            Player player,
            PlayerData data,
            CheckState state,
            ItemStack item,
            ViolationTracker tracker
    ) {
        if (item == null || state.isExemptMovement() || state.isMovementRecovering()) {
            return null;
        }
        long start = state.useStartMs();
        state.resetUseStart();
        if (start <= 0L) {
            return null;
        }
        long elapsed = System.currentTimeMillis() - start;
        Material mat = item.getType();
        long minMs;
        if (mat == Material.DRIED_KELP) {
            minMs = 600L; // vanilla 16 ticks = 800ms
        } else if (mat == Material.HONEY_BOTTLE) {
            minMs = 1650L; // vanilla 40 ticks = 2000ms
        } else {
            minMs = 1250L; // vanilla 32 ticks = 1600ms (with latency margin)
        }

        if (elapsed < minMs) {
            return flagImmediate(
                    data,
                    tracker,
                    String.format(Locale.US, "fast_consume item=%s dt=%dms min=%dms",
                            mat.name().toLowerCase(Locale.ROOT), elapsed, minMs),
                    true,
                    false
            );
        }
        reward(data, tracker);
        return null;
    }

    public FlagContext checkProjectileLaunch(
            Player player,
            PlayerData data,
            CheckState state,
            Projectile projectile,
            ViolationTracker tracker
    ) {
        if (projectile == null || state.isExemptMovement() || state.isMovementRecovering()) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (projectile instanceof EnderPearl) {
            long prevPearl = state.lastPearlMs();
            state.recordPearlMs(now);
            if (prevPearl > 0L) {
                long dt = now - prevPearl;
                if (dt < 850L) { // vanilla pearl cooldown is 20 ticks = 1000ms
                    return flagImmediate(
                            data,
                            tracker,
                            "pearl_delay dt=" + dt + "ms",
                            true,
                            false
                    );
                }
            }
            return null;
        }

        return null;
    }

    public FlagContext checkBowShoot(
            Player player,
            PlayerData data,
            CheckState state,
            ItemStack bow,
            float force,
            ViolationTracker tracker
    ) {
        if (bow == null || bow.getType() != Material.BOW || state.isExemptMovement() || state.isMovementRecovering()) {
            return null;
        }
        long now = System.currentTimeMillis();
        long start = state.useStartMs();
        state.resetUseStart();

        if (start > 0L && force >= 0.98F) {
            long chargeMs = now - start;
            if (chargeMs < 750L) { // full bow draw takes 20 ticks = 1000ms
                return flagImmediate(
                        data,
                        tracker,
                        String.format(Locale.US, "fast_bow_charge dt=%dms force=%.2f", chargeMs, force),
                        true,
                        false
                );
            }
        }
        reward(data, tracker);
        return null;
    }
}
