package me.everyone.oculusai.check.impl.combat;

import java.util.ArrayList;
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
import me.everyone.oculusai.player.combat.EntityTracker;
import me.everyone.oculusai.player.combat.MeleeHitbox;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;

/**
 * CombatHitbox (A) — Zero-expansion look-ray vs hitbox validation.
 *
 * Keeps spatial tolerance at Minecraft's physical precision limit (0.015 stationary /
 * 0.030 moving) so even minimal hitbox cheats fail to register hits, while
 * compensating bad internet via an RTT-centered interpolated history slice.
 */
public final class CombatHitboxA extends PacketCheck {

    private static final double STRICT_MARGIN = 0.042D;
    private static final double MOVING_MARGIN = 0.095D;
    private static final double TIGHT_STRICT_MARGIN = 0.015D;
    private static final double TIGHT_MOVING_MARGIN = 0.045D;
    private static final double MOB_MARGIN = 0.110D;
    private static final double CLIENT_LERP_MS = 160.0D;
    private static final double RAY_MAX_DISTANCE = 4.6D;

    public record CheckOutcome(boolean cancelHit, FlagContext flag) {
        public static final CheckOutcome PASS = new CheckOutcome(false, null);
    }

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
        return 2.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.35D;
    }

    @Override
    public int defaultMaxVl() {
        return 6;
    }

    public boolean allows(Location eye, BoundingBox target) {
        return !enabled() || testOnly()
                || MeleeHitbox.intersects(eye, target, STRICT_MARGIN, RAY_MAX_DISTANCE);
    }

    public CheckOutcome evaluateHitbox(
            Player attacker,
            PlayerData data,
            Entity victim,
            ViolationTracker tracker
    ) {
        if (attacker == null || victim == null || attacker.equals(victim)
                || attacker.getGameMode() == GameMode.CREATIVE) {
            return CheckOutcome.PASS;
        }
        World world = attacker.getWorld();
        if (world == null || !world.equals(victim.getWorld())) {
            return CheckOutcome.PASS;
        }
        if (CheckState.forPlayer(data).isMovementRecovering()) {
            return CheckOutcome.PASS;
        }

        boolean isPlayerVictim = victim instanceof Player;
        boolean hasTrackedHistory = isPlayerVictim || !plugin.tracker().recent(victim.getEntityId()).isEmpty();
        if (!hasTrackedHistory) {
            return CheckOutcome.PASS;
        }
        boolean eitherMoving = isHorizontallyMoving(victim) || isHorizontallyMoving(attacker);
        double margin = isPlayerVictim
                ? (eitherMoving ? MOVING_MARGIN : STRICT_MARGIN)
                : MOB_MARGIN;

        int attackerPing = safePing(attacker);
        int victimPing = isPlayerVictim ? safePing((Player) victim) : 0;
        long now = System.currentTimeMillis();

        // Center temporal compensation around actual RTT + vanilla 3-tick (150ms) client entity lerp.
        // Always include recent history down to 0ms for normal pings so smoothed getPing() lag
        // cannot create a blind gap between currentBox (0ms) and minAgeMs.
        long rttCenterMs = Math.min(700L, attackerPing + (victimPing / 3L));
        long jitterMs = Math.min(140L, 85L + (attackerPing / 5L));
        long minAgeMs = rttCenterMs <= 170L ? 0L : Math.max(0L, rttCenterMs - jitterMs);
        long maxAgeMs = Math.min(950L, rttCenterMs + jitterMs + (long) CLIENT_LERP_MS);

        Location currentEye = attacker.getEyeLocation();
        double rayLength = resolveRayLength(attacker);
        List<Location> candidateEyes = buildCandidateEyes(attacker, data, currentEye);

        BoundingBox currentBox = victim.getBoundingBox();
        double tightMargin = isPlayerVictim
                ? (eitherMoving ? TIGHT_MOVING_MARGIN : TIGHT_STRICT_MARGIN)
                : MOB_MARGIN;

        if (anyRayHits(candidateEyes, currentBox, tightMargin, rayLength)) {
            reward(data, tracker);
            return CheckOutcome.PASS;
        }

        if (hitsRttInterpolatedHistory(
                candidateEyes, victim, currentBox, world.getUID(), now, minAgeMs, maxAgeMs, tightMargin, rayLength)) {
            reward(data, tracker);
            return CheckOutcome.PASS;
        }

        // Hit missed the tight inner hitbox; check if it still grazed the outer margin.
        boolean outerHit = anyRayHits(candidateEyes, currentBox, margin, rayLength)
                || hitsRttInterpolatedHistory(
                        candidateEyes, victim, currentBox, world.getUID(), now, minAgeMs, maxAgeMs, margin, rayLength);
        if (outerHit) {
            FlagContext softFlag = flag(
                    data,
                    tracker,
                    0.55D,
                    String.format(Locale.US, "hitbox_edge target=%s ping=%dms slice=%d-%dms tight=%.3f",
                            victim.getName(), attackerPing, minAgeMs, maxAgeMs, tightMargin),
                    true,
                    false
            );
            return new CheckOutcome(!testOnly() && softFlag != null, softFlag);
        }

        FlagContext flagged = flag(
                data,
                tracker,
                1.05D,
                String.format(Locale.US, "hitbox_miss target=%s ping=%dms slice=%d-%dms margin=%.3f",
                        victim.getName(), attackerPing, minAgeMs, maxAgeMs, margin),
                true,
                false
        );
        return new CheckOutcome(!testOnly() && flagged != null, flagged);
    }

    public FlagContext checkHitbox(
            Player attacker,
            PlayerData data,
            Entity victim,
            ViolationTracker tracker
    ) {
        return evaluateHitbox(attacker, data, victim, tracker).flag();
    }

    private List<Location> buildCandidateEyes(Player attacker, PlayerData data, Location currentEye) {
        List<Location> eyes = new ArrayList<>(4);
        eyes.add(currentEye);

        float lastYaw = data.lastYaw();
        float lastPitch = data.lastPitch();
        boolean hasPrevRot = Float.isFinite(lastYaw) && Float.isFinite(lastPitch)
                && (Math.abs(lastYaw - currentEye.getYaw()) > 0.01F
                || Math.abs(lastPitch - currentEye.getPitch()) > 0.01F);
        if (hasPrevRot) {
            Location prevRot = currentEye.clone();
            prevRot.setYaw(lastYaw);
            prevRot.setPitch(lastPitch);
            eyes.add(prevRot);
        }

        // Include 1-tick-previous attacker eye position to absorb strafe/jump packet ordering.
        List<EntityTracker.Tracked> selfHist = plugin.tracker().recent(attacker.getEntityId());
        if (selfHist.size() >= 2) {
            EntityTracker.Tracked prev = selfHist.get(selfHist.size() - 2);
            if (currentEye.getWorld() != null && currentEye.getWorld().getUID().equals(prev.worldId())) {
                double eyeHeight = attacker.getEyeHeight();
                Location prevPos = new Location(currentEye.getWorld(), prev.x(), prev.y() + eyeHeight, prev.z(),
                        currentEye.getYaw(), currentEye.getPitch());
                eyes.add(prevPos);
                if (hasPrevRot) {
                    Location prevBoth = prevPos.clone();
                    prevBoth.setYaw(lastYaw);
                    prevBoth.setPitch(lastPitch);
                    eyes.add(prevBoth);
                }
            }
        }
        return eyes;
    }

    private boolean hitsRttInterpolatedHistory(
            List<Location> eyes,
            Entity victim,
            BoundingBox currentBox,
            UUID worldId,
            long now,
            long minAgeMs,
            long maxAgeMs,
            double margin,
            double rayLength
    ) {
        List<EntityTracker.Tracked> history = plugin.tracker().recent(victim.getEntityId());
        if (history.isEmpty()) {
            return false;
        }
        List<BoundingBox> sliceBoxes = new ArrayList<>(8);
        for (EntityTracker.Tracked sample : history) {
            long age = now - sample.at();
            if (age < minAgeMs || age > maxAgeMs || !worldId.equals(sample.worldId())) {
                continue;
            }
            double halfW = sample.width() * 0.5D;
            BoundingBox box = new BoundingBox(
                    sample.x() - halfW, sample.y(), sample.z() - halfW,
                    sample.x() + halfW, sample.y() + sample.height(), sample.z() + halfW);
            if (anyRayHits(eyes, box, margin, rayLength)) {
                return true;
            }
            sliceBoxes.add(box);
        }

        if (minAgeMs <= 100L) {
            sliceBoxes.add(currentBox);
        }

        BoundingBox scratch = new BoundingBox();
        for (int i = 0; i + 1 < sliceBoxes.size(); i++) {
            BoundingBox a = sliceBoxes.get(i);
            BoundingBox b = sliceBoxes.get(i + 1);
            if (lerpHits(eyes, a, b, 0.50D, margin, rayLength, scratch)
                    || lerpHits(eyes, a, b, 0.25D, margin, rayLength, scratch)
                    || lerpHits(eyes, a, b, 0.75D, margin, rayLength, scratch)) {
                return true;
            }
        }
        return false;
    }

    private static boolean lerpHits(
            List<Location> eyes,
            BoundingBox a,
            BoundingBox b,
            double t,
            double margin,
            double rayLength,
            BoundingBox scratch
    ) {
        double inv = 1.0D - t;
        scratch.resize(
                a.getMinX() * inv + b.getMinX() * t,
                a.getMinY() * inv + b.getMinY() * t,
                a.getMinZ() * inv + b.getMinZ() * t,
                a.getMaxX() * inv + b.getMaxX() * t,
                a.getMaxY() * inv + b.getMaxY() * t,
                a.getMaxZ() * inv + b.getMaxZ() * t);
        return anyRayHits(eyes, scratch, margin, rayLength);
    }

    private static boolean anyRayHits(List<Location> eyes, BoundingBox box, double margin, double rayLength) {
        for (Location eye : eyes) {
            if (MeleeHitbox.intersects(eye, box, margin, rayLength)) {
                return true;
            }
        }
        return false;
    }

    private static double resolveRayLength(Player attacker) {
        double base = RAY_MAX_DISTANCE;
        try {
            org.bukkit.attribute.Attribute attr = null;
            for (String name : new String[]{"ENTITY_INTERACTION_RANGE", "PLAYER_ENTITY_INTERACTION_RANGE"}) {
                try {
                    attr = org.bukkit.attribute.Attribute.valueOf(name);
                    break;
                } catch (IllegalArgumentException ignored) {
                }
            }
            if (attr != null) {
                var instance = attacker.getAttribute(attr);
                if (instance != null && Double.isFinite(instance.getValue())) {
                    base = Math.max(base, instance.getValue() + 1.2D);
                }
            }
        } catch (Throwable ignored) {
        }
        return base;
    }

    private boolean isHorizontallyMoving(Entity victim) {
        org.bukkit.util.Vector vel = victim.getVelocity();
        if (vel.getX() * vel.getX() + vel.getZ() * vel.getZ() > 0.0025D) {
            return true;
        }
        List<EntityTracker.Tracked> history = plugin.tracker().recent(victim.getEntityId());
        if (history.size() >= 2) {
            int from = Math.max(0, history.size() - 4);
            EntityTracker.Tracked prev = history.get(from);
            EntityTracker.Tracked curr = history.get(history.size() - 1);
            double dx = curr.x() - prev.x();
            double dy = curr.y() - prev.y();
            double dz = curr.z() - prev.z();
            return dx * dx + dy * dy + dz * dz > 0.0025D;
        }
        return false;
    }

    private static int safePing(Player player) {
        try {
            return Math.max(0, Math.min(700, player.getPing()));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    @Override
    public FlagContext onPacket(Player player, PlayerData data, CheckState state,
                                PacketFrame frame, ViolationTracker tracker) {
        return null;
    }
}
