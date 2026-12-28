package me.everyone.oculusai.check.impl.combat;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.check.engine.world.WorldProbe;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.player.combat.EntityTracker;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * CombatWall (A) — Multi-ray 3D DDA line-of-sight check.
 * Traces up to 7 rays from the attacker's eye to the victim's actual BoundingBox
 * (center, head, feet, and 4 body corners) using zero-allocation 3D voxel DDA.
 * Early-exits on the first unobstructed ray; flags & cancels only when ALL 7 rays
 * are blocked by full solid occluding walls.
 */
public final class CombatWallA extends PacketCheck {

    private static final double MIN_DIST_SQ = 1.44D; // 1.2 blocks (skip point-blank)
    private static final double BOX_INSET = 0.04D;

    public CombatWallA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatWall", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 2.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.45D;
    }

    @Override
    public int defaultMaxVl() {
        return 6;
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

    public FlagContext checkLineOfSight(
            Player attacker,
            PlayerData data,
            Entity victim,
            ViolationTracker tracker
    ) {
        if (attacker == null || victim == null || attacker.equals(victim)) {
            return null;
        }
        World world = attacker.getWorld();
        if (world == null || !world.equals(victim.getWorld())) {
            return null;
        }
        if (CheckState.forPlayer(data).isMovementRecovering()) {
            return null;
        }

        Location eye = attacker.getEyeLocation();
        double ox = eye.getX();
        double oy = eye.getY();
        double oz = eye.getZ();

        BoundingBox box = victim.getBoundingBox();
        double cx = box.getCenterX();
        double cy = box.getCenterY();
        double cz = box.getCenterZ();

        double dSq = (cx - ox) * (cx - ox) + (cy - oy) * (cy - oy) + (cz - oz) * (cz - oz);
        if (dSq < MIN_DIST_SQ) {
            return null;
        }

        if (isBoxVisible(world, box, ox, oy, oz)) {
            reward(data, tracker);
            return null;
        }

        // Check attacker's 1-tick previous eye position to absorb corner-peek packet ordering.
        double prevOx = ox;
        double prevOy = oy;
        double prevOz = oz;
        boolean hasPrevEye = false;
        List<EntityTracker.Tracked> selfHist = plugin.tracker().recent(attacker.getEntityId());
        if (selfHist.size() >= 2) {
            EntityTracker.Tracked prev = selfHist.get(selfHist.size() - 2);
            if (world.getUID().equals(prev.worldId())) {
                prevOx = prev.x();
                prevOy = prev.y() + attacker.getEyeHeight();
                prevOz = prev.z();
                hasPrevEye = true;
                if (isBoxVisible(world, box, prevOx, prevOy, prevOz)) {
                    reward(data, tracker);
                    return null;
                }
            }
        }

        // Check RTT-compensated recent positions for tracked targets (players & NPCs).
        List<EntityTracker.Tracked> victimHist = plugin.tracker().recent(victim.getEntityId());
        if (!victimHist.isEmpty()) {
            long now = System.currentTimeMillis();
            UUID worldId = world.getUID();
            for (int i = victimHist.size() - 1; i >= 0; i--) {
                EntityTracker.Tracked sample = victimHist.get(i);
                if (now - sample.at() > 380L || !worldId.equals(sample.worldId())) {
                    continue;
                }
                double halfW = sample.width() * 0.5D;
                BoundingBox histBox = new BoundingBox(
                        sample.x() - halfW, sample.y(), sample.z() - halfW,
                        sample.x() + halfW, sample.y() + sample.height(), sample.z() + halfW);
                if (isBoxVisible(world, histBox, ox, oy, oz)
                        || (hasPrevEye && isBoxVisible(world, histBox, prevOx, prevOy, prevOz))) {
                    reward(data, tracker);
                    return null;
                }
            }
        } else if (!(victim instanceof Player)) {
            // Untracked mobs lack RTT history; skip airborne/moving mobs (e.g. jumping Slimes)
            // whose server box can already be behind a corner/ledge on the server tick.
            Vector vel = victim.getVelocity();
            if (!victim.isOnGround() || vel.lengthSquared() > 0.0025D) {
                return null;
            }
        }

        double dist = Math.sqrt(dSq);
        return flag(
                data,
                tracker,
                1.0D,
                String.format(Locale.US, "through_wall target=%s dist=%.2f", victim.getName(), dist),
                true,
                false
        );
    }

    private static boolean isBoxVisible(World world, BoundingBox box, double ox, double oy, double oz) {
        double cx = box.getCenterX();
        double cy = box.getCenterY();
        double cz = box.getCenterZ();

        // Early-exit on the first unobstructed ray (99.9% of legit hits finish on ray #1).
        if (isRayClear(world, box, ox, oy, oz, cx, cy, cz)) {
            return true;
        }
        double minX = box.getMinX() + BOX_INSET;
        double maxX = box.getMaxX() - BOX_INSET;
        double minY = box.getMinY() + 0.06D;
        double maxY = box.getMaxY() - 0.06D;
        double minZ = box.getMinZ() + BOX_INSET;
        double maxZ = box.getMaxZ() - BOX_INSET;

        return isRayClear(world, box, ox, oy, oz, cx, maxY, cz)
                || isRayClear(world, box, ox, oy, oz, cx, minY, cz)
                || isRayClear(world, box, ox, oy, oz, minX, maxY, minZ)
                || isRayClear(world, box, ox, oy, oz, maxX, maxY, maxZ)
                || isRayClear(world, box, ox, oy, oz, minX, maxY, maxZ)
                || isRayClear(world, box, ox, oy, oz, maxX, maxY, minZ)
                || isRayClear(world, box, ox, oy, oz, minX, minY, minZ)
                || isRayClear(world, box, ox, oy, oz, maxX, minY, maxZ)
                || isRayClear(world, box, ox, oy, oz, minX, minY, maxZ)
                || isRayClear(world, box, ox, oy, oz, maxX, minY, minZ);
    }

    /**
     * Zero-allocation 3D Amanatides & Woo voxel DDA ray traversal.
     * Returns true if no full solid occluding block intersects the segment (ox,oy,oz) -> (tx,ty,tz).
     */
    private static boolean isRayClear(World world, BoundingBox box,
            double ox, double oy, double oz, double tx, double ty, double tz) {
        org.bukkit.util.Vector origin = new org.bukkit.util.Vector(ox, oy, oz);
        org.bukkit.util.Vector direction = new org.bukkit.util.Vector(tx - ox, ty - oy, tz - oz);
        double length = direction.length();
        if (length < 1e-8 || box.contains(origin)) return true;
        var hit = box.rayTrace(origin, direction.clone().normalize(), length + 1e-6);
        if (hit != null) {
            // A hit ends on the near face. Blocks behind that face, even inside
            // a large slime's box, cannot obstruct the attack before it lands.
            var end = hit.getHitPosition().subtract(direction.normalize().multiply(1e-6));
            tx = end.getX(); ty = end.getY(); tz = end.getZ();
        }
        return traceClear(world, ox, oy, oz, tx, ty, tz);
    }

    private static boolean traceClear(
            World world,
            double ox, double oy, double oz,
            double tx, double ty, double tz
    ) {
        double dx = tx - ox;
        double dy = ty - oy;
        double dz = tz - oz;

        int x = (int) Math.floor(ox);
        int y = (int) Math.floor(oy);
        int z = (int) Math.floor(oz);

        int endX = (int) Math.floor(tx);
        int endY = (int) Math.floor(ty);
        int endZ = (int) Math.floor(tz);

        if (x == endX && y == endY && z == endZ) {
            return true;
        }

        int stepX = dx > 0.0D ? 1 : (dx < 0.0D ? -1 : 0);
        int stepY = dy > 0.0D ? 1 : (dy < 0.0D ? -1 : 0);
        int stepZ = dz > 0.0D ? 1 : (dz < 0.0D ? -1 : 0);

        double tDeltaX = stepX != 0 ? Math.abs(1.0D / dx) : Double.POSITIVE_INFINITY;
        double tDeltaY = stepY != 0 ? Math.abs(1.0D / dy) : Double.POSITIVE_INFINITY;
        double tDeltaZ = stepZ != 0 ? Math.abs(1.0D / dz) : Double.POSITIVE_INFINITY;

        double tMaxX = stepX > 0 ? ((x + 1.0D - ox) * tDeltaX)
                : (stepX < 0 ? ((ox - x) * tDeltaX) : Double.POSITIVE_INFINITY);
        double tMaxY = stepY > 0 ? ((y + 1.0D - oy) * tDeltaY)
                : (stepY < 0 ? ((oy - y) * tDeltaY) : Double.POSITIVE_INFINITY);
        double tMaxZ = stepZ > 0 ? ((z + 1.0D - oz) * tDeltaZ)
                : (stepZ < 0 ? ((oz - z) * tDeltaZ) : Double.POSITIVE_INFINITY);

        int lastCx = Integer.MIN_VALUE;
        int lastCz = Integer.MIN_VALUE;

        // Max 24 voxel steps (covers > 12 blocks reach)
        for (int step = 0; step < 24; step++) {
            // Cross tied voxel boundaries together. Visiting the side voxel at a
            // corner would mistake a zero-length contact for an obstructing wall.
            int axes = crossingAxes(tMaxX, tMaxY, tMaxZ);
            if ((axes & 1) != 0) { x += stepX; tMaxX += tDeltaX; }
            if ((axes & 2) != 0) { y += stepY; tMaxY += tDeltaY; }
            if ((axes & 4) != 0) { z += stepZ; tMaxZ += tDeltaZ; }

            if (x == endX && y == endY && z == endZ) {
                return true;
            }

            int cx = x >> 4;
            int cz = z >> 4;
            if (cx != lastCx || cz != lastCz) {
                if (!world.isChunkLoaded(cx, cz)) {
                    return true;
                }
                lastCx = cx;
                lastCz = cz;
            }

            Material mat = world.getBlockAt(x, y, z).getType();
            if (WorldProbe.isFullOpaqueWall(mat)) {
                return false;
            }
        }
        return true;
    }

    static int crossingAxes(double x, double y, double z) {
        double next = Math.min(x, Math.min(y, z));
        if (!Double.isFinite(next)) return 0;
        double tolerance = 1.0E-12D;
        return (Math.abs(x - next) <= tolerance ? 1 : 0)
                | (Math.abs(y - next) <= tolerance ? 2 : 0)
                | (Math.abs(z - next) <= tolerance ? 4 : 0);
    }
}
