package me.everyone.oculusai.check.engine;

import me.everyone.oculusai.OculusAI;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * Enforces 0.5s movement lock & forced air-gravity pullback when Simulation flags:
 * - HORIZONTAL: locks player at last valid anchor for 500ms; if they keep sending invalid movement
 *   during the lock, the lock extends and keeps flagging.
 * - AIR_GRAVITY: pulls airborne player down every tick at exact vanilla gravity speed until landing
 *   or until invalid movement stops.
 */
public final class SetbackController {

    private final OculusAI plugin;

    public SetbackController(OculusAI plugin) {
        this.plugin = plugin;
    }

    public void onFlag(Player player, CheckState state, FlagContext flag) {
        if (!plugin.config().motionFlagsEnabled() || player == null || !player.isOnline() || flag == null || !flag.setback()) {
            return;
        }
        Location anchor = state.lastValidLocation();
        if (anchor == null) {
            anchor = state.lastSafeLocation();
        }
        if (anchor == null) {
            anchor = player.getLocation();
        }
        state.beginOrExtendLock(flag.setbackMode(), anchor, flag.predictedDy());
        enforceActiveLock(player, state);
    }

    public void enforceActiveLock(Player player, CheckState state) {
        if (!plugin.config().motionFlagsEnabled() || player == null || !player.isOnline()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (state.isElytraTransition(System.nanoTime())) {
            state.clearLock();
            return;
        }
        if (!state.isSetbackLocked(now)) {
            return;
        }
        if (!state.canSendSetbackTeleport(now)) {
            return;
        }

        FlagContext.SetbackMode mode = state.activeLockMode();
        Location anchor = state.lockAnchor();
        if (anchor == null || anchor.getWorld() == null) {
            return;
        }

        if (mode == FlagContext.SetbackMode.HORIZONTAL) {
            Location target = anchor.clone();
            target.setYaw(state.yaw());
            target.setPitch(state.pitch());
            plugin.platform().onEntity(player, () -> {
                if (!plugin.config().motionFlagsEnabled() || !player.isOnline()
                        || !state.isSetbackLocked(System.currentTimeMillis())
                        || state.activeLockMode() != mode || state.isElytraTransition(System.nanoTime())) {
                    return;
                }
                state.updateLockAnchor(target, 0.0D);
                state.markSelfVelocity();
                Location current = player.getLocation();
                if (current.getWorld() != target.getWorld() || current.distanceSquared(target) > 1.0E-8D) {
                    state.markSetbackTeleport();
                    player.teleport(target);
                }
                player.setVelocity(new Vector(0.0D, Math.min(player.getVelocity().getY(), 0.0D), 0.0D));
            });
            return;
        }

        if (mode == FlagContext.SetbackMode.AIR_GRAVITY) {
            World world = anchor.getWorld();
            double nextFallDy = Math.max(-3.5D, (state.lockFallDy() - PhysicsConstants.GRAVITY) * PhysicsConstants.VERTICAL_DRAG);
            final Location base = anchor.clone();
            final double fallStep = nextFallDy;

            plugin.platform().onEntity(player, () -> {
                if (!plugin.config().motionFlagsEnabled() || !player.isOnline()
                        || !state.isSetbackLocked(System.currentTimeMillis())
                        || state.activeLockMode() != mode || state.isElytraTransition(System.nanoTime())) {
                    return;
                }
                double nextY = base.getY() + fallStep;
                Block feet = world.getBlockAt(
                        (int) Math.floor(base.getX()),
                        (int) Math.floor(nextY),
                        (int) Math.floor(base.getZ())
                );
                if (feet.getType().isSolid()) {
                    Location landed = new Location(
                            world,
                            base.getX(),
                            Math.floor(nextY) + 1.0D,
                            base.getZ(),
                            state.yaw(),
                            state.pitch()
                    );
                    state.updateLockAnchor(landed, 0.0D);
                    state.markSelfVelocity();
                    state.markSetbackTeleport();
                    player.teleport(landed);
                    player.setVelocity(new Vector(0.0D, 0.0D, 0.0D));
                    return;
                }
                Location pulled = new Location(world, base.getX(), nextY, base.getZ(), state.yaw(), state.pitch());
                state.updateLockAnchor(pulled, fallStep);
                state.markSelfVelocity();
                state.markSetbackTeleport();
                player.teleport(pulled);
                player.setVelocity(new Vector(0.0D, fallStep, 0.0D));
            });
        }
    }
}
