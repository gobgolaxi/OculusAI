package me.everyone.oculusai.check.impl.player;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.EnvironmentSnapshot;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.inventory.ItemStack;

/**
 * ItemDelay (A) — Enforces vanilla Minecraft cooldowns & action delays:
 * - FastConsume (food 32t / kelp 16t / honey 40t)
 * - FastThrow / PearlDelay (vanilla 4-tick rightClickDelay & 20-tick pearl cooldown)
 * - FastBow (minimum bow release / full-charge timing)
 * - FastPlace (block placement rate beyond human/vanilla limits)
 * - JumpDelay (impossible jump cadence in open air or under a 2-block ceiling)
 */
public final class ItemDelayA extends PacketCheck {

    public ItemDelayA(OculusAI plugin) {
        super(plugin, CheckCategory.PLAYER, "ItemDelay", "A");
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
        if (!frame.isMovement() || !frame.hasPosition() || state.isExemptMovement()) {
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
                if (!underCeiling && (elapsedMs < 380L || (tickDelta >= 0L && tickDelta < 8L))) {
                    return flag(
                            data,
                            tracker,
                            1.0D,
                            String.format(Locale.US, "jump_delay_open dt=%dms ticks=%d", elapsedMs, tickDelta),
                            false,
                            true
                    );
                }
                if (underCeiling && elapsedMs < 85L) {
                    return flag(
                            data,
                            tracker,
                            1.0D,
                            String.format(Locale.US, "jump_delay_ceiling dt=%dms", elapsedMs),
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
        if (item == null || state.isExemptMovement()) {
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
        if (projectile == null || state.isExemptMovement()) {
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

        // Ignore arrows/tridents (handled by bow shoot)
        String typeName = projectile.getType().name();
        if (typeName.contains("ARROW") || typeName.contains("TRIDENT") || typeName.contains("FISHING")) {
            return null;
        }

        long prev = state.lastProjectileMs();
        state.recordProjectileMs(now);
        if (prev > 0L) {
            long dt = now - prev;
            if (dt < 135L) { // vanilla right-click itemUseCooldown = 4 ticks (200ms)
                return flag(
                        data,
                        tracker,
                        1.0D,
                        "fast_throw type=" + typeName.toLowerCase(Locale.ROOT) + " dt=" + dt + "ms",
                        true,
                        false
                );
            }
        }
        reward(data, tracker);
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
        if (bow == null || bow.getType() != Material.BOW || state.isExemptMovement()) {
            return null;
        }
        long now = System.currentTimeMillis();
        long prevShot = state.lastBowShootMs();
        state.recordBowShootMs(now);
        long start = state.useStartMs();
        state.resetUseStart();

        if (prevShot > 0L && (now - prevShot) < 120L) {
            return flagImmediate(
                    data,
                    tracker,
                    "fast_bow_spam dt=" + (now - prevShot) + "ms",
                    true,
                    false
            );
        }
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

    public FlagContext checkBlockPlaceDelay(
            Player player,
            PlayerData data,
            CheckState state,
            ViolationTracker tracker
    ) {
        if (player.getGameMode() == GameMode.CREATIVE || state.isExemptMovement()) {
            return null;
        }
        long now = System.currentTimeMillis();
        long prev = state.lastBlockPlaceMs();
        state.recordBlockPlaceMs(now);
        if (prev > 0L) {
            long dt = now - prev;
            if (dt < 40L) {
                return flag(
                        data,
                        tracker,
                        0.75D,
                        "fast_place dt=" + dt + "ms",
                        true,
                        false
                );
            }
        }
        reward(data, tracker);
        return null;
    }
}
