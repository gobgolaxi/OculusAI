package me.everyone.oculusai.check.engine;

import me.everyone.oculusai.check.engine.physics.PhysicsConstants;
import me.everyone.oculusai.check.engine.world.EnvironmentSnapshot;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.World;

public final class CheckState {

    public static final long SETBACK_LOCK_MS = 1_000L;

    private boolean initialized;
    private double x;
    private double y;
    private double z;
    private double lastX;
    private double lastY;
    private double lastZ;
    private double deltaX;
    private double deltaY;
    private double deltaZ;
    private double lastDeltaX;
    private double lastDeltaY;
    private double lastDeltaZ;

    private float yaw;
    private float pitch;
    private float lastYaw;
    private float lastPitch;

    private boolean onGround;
    private boolean lastOnGround;
    private int groundTicks;
    private int airTicks;

    private boolean sprinting;
    private boolean sneaking;

    private int lastHeldSlot = -1;
    private int swapCurrentSlot = -1;
    private int swapPrevSlot = -1;
    private long lastSlotSwitchMs;
    private boolean actionSinceSlotSwitch;
    private long useStartMs;
    private long lastJumpTakeoffMs;
    private long lastJumpTakeoffTick = -1L;
    private long lastPearlMs;

    // FakeLag / Blink / Choke tracking
    private long lastMovementMs;
    private long lastStallGapMs;
    private long stallBurstStartMs;
    private int stallBurstCount;
    private double stallBurstDist;
    private int lagPulseCount;
    private long lagPulseWindowStartMs;
    private boolean swungSinceFlying;
    private boolean attackedSinceFlying;
    private int lastAttackTargetId = -1;
    private long lastAttackTick = -1L;
    private long lastFlyingTick = -1L;
    private int flyingPacketsThisTick;
    private long lastFlyingNanos;
    private long previousFlyingNanos;
    private long inventoryOpenedNanos;
    private long movementRecoveryUntilNanos;
    private boolean previousMovementHadPosition;
    private boolean consecutivePositions;
    private int simulationDeviation;

    private int teleportExemptTicks;
    private volatile boolean instantKickPending;
    private long serverTeleportGraceUntilMs;
    private int velocityExemptTicks;
    private int pluginMotionExemptTicks;
    private int joinExemptTicks = 60;

    // Vertical packet-clip (Mace) tracking
    private boolean verticalSpikeActive;
    private double verticalSpikeStartY;
    private double verticalSpikePeakY;
    private double verticalSpikeLastDy;
    private int verticalSpikePackets;
    private int verticalSpikeAbnormalUp;
    private long verticalSpikeStartMs;

    private int fireworkBoostTicks;
    private int glidingSamples;
    private Boolean elytraEquipped;
    private int elytraChangeSamples;
    private long elytraTransitionUntilNanos;
    private int glideExitSamples;
    private int usingItemTicks;
    private int recentUseItemTicks;
    private double velocityHorizontal;
    private double velocityVertical;

    // Pending knockback verification for Anti-KB simulation
    private int pendingKbTicks;
    private double pendingKbVx;
    private double pendingKbVy;
    private double pendingKbVz;
    private double bestKbVertRatio;
    private double bestKbHorizRatio;
    private int flowingWaterStillTicks;
    private int jesusTicks;
    private long lastTotemPopMs;

    // Timer balance (token bucket: +50ms per movement packet, -elapsedMs real time)
    private double timerBalanceMs = -150.0D;
    private long lastTimerNanos;

    // 0.5-second active setback lock state
    private long setbackLockUntilMs;
    private FlagContext.SetbackMode activeLockMode = FlagContext.SetbackMode.NONE;
    private Location lockAnchor;
    private double lockFallDy = -PhysicsConstants.GRAVITY;
    private long lastSetbackTeleportMs;
    private int pendingSetbackConfirms;
    private int pendingSelfVelocities;
    private long selfVelocityUntilMs;

    private volatile EnvironmentSnapshot environment = EnvironmentSnapshot.DEFAULT;
    private Location environmentPosition;
    private UUID environmentWorldId;
    private int envCellX;
    private int envCellY;
    private int envCellZ;
    private long environmentNanos;
    private long environmentProbeTick = Long.MIN_VALUE;

    public synchronized boolean isInitialized() {
        return initialized;
    }

    public synchronized Location movementPosition(org.bukkit.World world) {
        return initialized ? new Location(world, x, y, z) : null;
    }

    public synchronized void updateEnvironment(EnvironmentSnapshot snapshot, Location position, long nanos) {
        this.environment = snapshot;
        environmentPosition = position == null ? null : position.clone();
        if (position != null && position.getWorld() != null) {
            environmentWorldId = position.getWorld().getUID();
            envCellX = (int) Math.floor(position.getX() * 4.0D);
            envCellY = (int) Math.floor(position.getY() * 8.0D);
            envCellZ = (int) Math.floor(position.getZ() * 4.0D);
        } else {
            environmentWorldId = null;
        }
        environmentNanos = nanos;
        environmentProbeTick = Long.MIN_VALUE;
    }

    synchronized EnvironmentSnapshot environmentIfCached(World world, long tick, long maxAgeTicks) {
        if (!initialized || world == null || environmentWorldId == null
                || !environmentWorldId.equals(world.getUID())) {
            return null;
        }
        long age = tick - environmentProbeTick;
        if (age < 0L || age >= maxAgeTicks) {
            return null;
        }
        if ((int) Math.floor(this.x * 4.0D) != envCellX
                || (int) Math.floor(this.y * 8.0D) != envCellY
                || (int) Math.floor(this.z * 4.0D) != envCellZ) {
            return null;
        }
        return environment;
    }

    synchronized EnvironmentSnapshot environmentAt(Location position, long tick) {
        if (position == null || position.getWorld() == null || environmentWorldId == null) {
            return null;
        }
        return environmentProbeTick == tick
                && environmentWorldId.equals(position.getWorld().getUID())
                && (int) Math.floor(position.getX() * 4.0D) == envCellX
                && (int) Math.floor(position.getY() * 8.0D) == envCellY
                && (int) Math.floor(position.getZ() * 4.0D) == envCellZ
                ? environment : null;
    }

    synchronized void recordEnvironmentProbe(EnvironmentSnapshot snapshot, Location position,
                                             long nanos, long tick) {
        updateEnvironment(snapshot, position, nanos);
        environmentProbeTick = tick;
    }

    public synchronized boolean environmentMatches(Location position, long now) {
        if (environmentPosition == null || position == null || position.getWorld() == null
                || !position.getWorld().equals(environmentPosition.getWorld())
                || now < environmentNanos || now - environmentNanos > 150_000_000L) return false;
        return environmentPosition.distanceSquared(position) <= 0.0025D;
    }
    private int iceTicks;
    private int liquidTicks;
    private int climbTicks;
    private int ceilingTicks;
    private int stairsTicks;

    private Location lastSafeLocation;
    private Location lastValidLocation;

    public synchronized void updateEnvironment(EnvironmentSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        this.environment = snapshot;
        if (snapshot.onIce()) {
            iceTicks = 12;
        } else if (iceTicks > 0) {
            iceTicks--;
        }
        if (snapshot.inWater() || snapshot.inLava()) {
            liquidTicks = 8;
        } else if (liquidTicks > 0) {
            liquidTicks--;
        }
        if (snapshot.onClimbable()) {
            climbTicks = 6;
        } else if (climbTicks > 0) {
            climbTicks--;
        }
        if (snapshot.underCeiling()) {
            ceilingTicks = 8;
        } else if (ceilingTicks > 0) {
            ceilingTicks--;
        }
        if (snapshot.nearStairsOrSlab()) {
            stairsTicks = 6;
        } else if (stairsTicks > 0) {
            stairsTicks--;
        }
    }

    public synchronized void updateMovement(PacketFrame frame, Location fallbackWorld) {
        updateMovement(frame, fallbackWorld != null ? fallbackWorld.getWorld() : null, fallbackWorld);
    }

    public synchronized void updateMovement(PacketFrame frame, World world, Location fallbackWorld) {
        consecutivePositions = previousMovementHadPosition && frame.hasPosition();
        previousMovementHadPosition = frame.hasPosition();
        if (!initialized) {
            this.x = frame.hasPosition() ? frame.x() : (fallbackWorld != null ? fallbackWorld.getX() : 0.0D);
            this.y = frame.hasPosition() ? frame.y() : (fallbackWorld != null ? fallbackWorld.getY() : 0.0D);
            this.z = frame.hasPosition() ? frame.z() : (fallbackWorld != null ? fallbackWorld.getZ() : 0.0D);
            this.lastX = this.x;
            this.lastY = this.y;
            this.lastZ = this.z;
            this.yaw = frame.hasRotation() ? frame.yaw() : (fallbackWorld != null ? fallbackWorld.getYaw() : 0.0F);
            this.pitch = frame.hasRotation() ? frame.pitch() : (fallbackWorld != null ? fallbackWorld.getPitch() : 0.0F);
            this.lastYaw = this.yaw;
            this.lastPitch = this.pitch;
            this.onGround = frame.onGround();
            this.lastOnGround = frame.onGround();
            this.initialized = true;
            World resolvedWorld = world != null ? world : (fallbackWorld != null ? fallbackWorld.getWorld() : null);
            if (resolvedWorld != null) {
                Location loc = new Location(resolvedWorld, this.x, this.y, this.z, this.yaw, this.pitch);
                this.lastSafeLocation = loc;
                this.lastValidLocation = loc;
            }
        } else {
            this.lastX = this.x;
            this.lastY = this.y;
            this.lastZ = this.z;
            this.lastDeltaX = this.deltaX;
            this.lastDeltaY = this.deltaY;
            this.lastDeltaZ = this.deltaZ;
            this.lastYaw = this.yaw;
            this.lastPitch = this.pitch;
            this.lastOnGround = this.onGround;

            if (frame.hasPosition()) {
                this.x = frame.x();
                this.y = frame.y();
                this.z = frame.z();
            }
            if (frame.hasRotation()) {
                this.yaw = frame.yaw();
                this.pitch = frame.pitch();
            }
            this.onGround = frame.onGround();
            this.deltaX = this.x - this.lastX;
            this.deltaY = this.y - this.lastY;
            this.deltaZ = this.z - this.lastZ;
        }

        World activeWorld = world != null ? world : (fallbackWorld != null ? fallbackWorld.getWorld() : null);
        if (this.onGround) {
            this.groundTicks++;
            this.airTicks = 0;
            if (!isSetbackLocked(System.currentTimeMillis()) && activeWorld != null) {
                this.lastSafeLocation = new Location(activeWorld, this.x, this.y, this.z, this.yaw, this.pitch);
            }
        } else {
            this.airTicks++;
            this.groundTicks = 0;
        }

        if (frame.serverTick() == this.lastFlyingTick) {
            this.flyingPacketsThisTick++;
        } else {
            this.lastFlyingTick = frame.serverTick();
            this.flyingPacketsThisTick = 1;
        }
        long gapNanos = frame.timestampNanos() - this.lastFlyingNanos;
        if ((this.lastFlyingNanos > 0L && (gapNanos > 150_000_000L || (gapNanos < 10_000_000L && this.flyingPacketsThisTick > 1)))
                || this.flyingPacketsThisTick > 3) {
            movementRecoveryUntilNanos = frame.timestampNanos() + 500_000_000L;
        }
        this.previousFlyingNanos = this.lastFlyingNanos;
        this.lastFlyingNanos = frame.timestampNanos();
        this.swungSinceFlying = false;
        this.attackedSinceFlying = false;

        if (teleportExemptTicks > 0) {
            teleportExemptTicks--;
        }
        if (velocityExemptTicks > 0) {
            velocityExemptTicks--;
            if (velocityExemptTicks == 0) {
                velocityHorizontal = 0.0D;
                velocityVertical = 0.0D;
            }
        }
        if (pluginMotionExemptTicks > 0) {
            pluginMotionExemptTicks--;
        }
        if (joinExemptTicks > 0) {
            joinExemptTicks--;
        }
        if (fireworkBoostTicks > 0) {
            fireworkBoostTicks--;
        }
    }

    public synchronized double recordTimerPacket(long nowNanos) {
        if (lastTimerNanos == 0L || isExemptMovement()) {
            lastTimerNanos = nowNanos;
            timerBalanceMs = -150.0D;
            return timerBalanceMs;
        }
        double elapsedMs = (nowNanos - lastTimerNanos) / 1_000_000.0D;
        lastTimerNanos = nowNanos;
        // Preserve the credit from a stall for its catch-up packets, including packets
        // delivered in the same millisecond. Arrival batching must not create time.
        timerBalanceMs = Math.max(-1_500.0D, timerBalanceMs + 50.0D - Math.max(0.0D, elapsedMs));

        return timerBalanceMs;
    }

    public synchronized int confirmSimulationDeviation(int deviation) {
        int confirmed = simulationDeviation & deviation;
        simulationDeviation = deviation;
        return confirmed;
    }

    public synchronized void inventoryOpened(long nanos) {
        inventoryOpenedNanos = nanos;
    }

    public synchronized boolean hasFreshContainerMovement(long nanos) {
        return inventoryOpenedNanos != 0L && previousFlyingNanos - inventoryOpenedNanos >= 500_000_000L
                && nanos - lastFlyingNanos >= 0L && nanos - lastFlyingNanos <= 150_000_000L
                && consecutivePositions && !isMovementRecovering();
    }

    public synchronized boolean hasConsecutivePositions() { return consecutivePositions; }

    public synchronized boolean isMovementRecovering() {
        return lastFlyingNanos < movementRecoveryUntilNanos;
    }

    public synchronized double timerBalanceMs() { return timerBalanceMs; }

    public synchronized void resetTimerBalance() {
        timerBalanceMs = -1000.0D;
    }

    public synchronized void tickUsingItem(boolean handRaised) {
        if (handRaised) {
            if (usingItemTicks == 0) {
                useStartMs = System.currentTimeMillis();
            }
            usingItemTicks++;
            recentUseItemTicks = 1; // 1-tick sticky window catches 1-tick release/repress without post-eat FP
        } else {
            if (recentUseItemTicks > 0) {
                recentUseItemTicks--;
            } else {
                usingItemTicks = 0;
                useStartMs = 0L;
            }
        }
    }

    public synchronized void markUseStart(long nowMs) {
        if (useStartMs == 0L) {
            useStartMs = nowMs;
        }
    }

    public synchronized long useStartMs() { return useStartMs; }
    public synchronized void resetUseStart() { this.useStartMs = 0L; }

    public synchronized void recordSlotSwitch(int newSlot, long nowMs) {
        this.swapPrevSlot = this.swapCurrentSlot;
        this.swapCurrentSlot = newSlot;
        this.lastSlotSwitchMs = nowMs;
        this.actionSinceSlotSwitch = false;
    }

    public synchronized int swapCurrentSlot() { return swapCurrentSlot; }
    public synchronized int swapPrevSlot() { return swapPrevSlot; }
    public synchronized long lastSlotSwitchMs() { return lastSlotSwitchMs; }
    public synchronized boolean actionSinceSlotSwitch() { return actionSinceSlotSwitch; }
    public synchronized void markActionSinceSlotSwitch() { this.actionSinceSlotSwitch = true; }

    public synchronized long lastJumpTakeoffMs() { return lastJumpTakeoffMs; }
    public synchronized long lastJumpTakeoffTick() { return lastJumpTakeoffTick; }
    public synchronized void recordJumpTakeoff(long nowMs, long tick) {
        this.lastJumpTakeoffMs = nowMs;
        this.lastJumpTakeoffTick = tick;
    }

    public synchronized long lastPearlMs() { return lastPearlMs; }
    public synchronized void recordPearlMs(long nowMs) { this.lastPearlMs = nowMs; }

    public synchronized long lastMovementMs() { return lastMovementMs; }
    public synchronized void recordMovementMs(long nowMs) { this.lastMovementMs = nowMs; }

    public synchronized long lastStallGapMs() { return lastStallGapMs; }
    public synchronized void beginStallBurst(long gapMs, long nowMs) {
        this.lastStallGapMs = gapMs;
        this.stallBurstStartMs = nowMs;
        this.stallBurstCount = 1;
        this.stallBurstDist = 0.0D;
    }

    public synchronized int appendStallBurst(double dist, long nowMs) {
        if (stallBurstStartMs == 0L || (nowMs - stallBurstStartMs) > 120L) {
            stallBurstStartMs = 0L;
            stallBurstCount = 0;
            stallBurstDist = 0.0D;
            return 0;
        }
        stallBurstCount++;
        stallBurstDist += dist;
        return stallBurstCount;
    }

    public synchronized double stallBurstDist() { return stallBurstDist; }
    public synchronized long stallBurstStartMs() { return stallBurstStartMs; }
    public synchronized void resetStallBurst() {
        this.stallBurstStartMs = 0L;
        this.stallBurstCount = 0;
        this.stallBurstDist = 0.0D;
        this.lastStallGapMs = 0L;
    }

    public synchronized int recordLagPulse(long nowMs) {
        if (lagPulseWindowStartMs == 0L || (nowMs - lagPulseWindowStartMs) > 10_000L) {
            lagPulseWindowStartMs = nowMs;
            lagPulseCount = 1;
        } else {
            lagPulseCount++;
        }
        return lagPulseCount;
    }

    public synchronized boolean isActivelyUsingItem() {
        return usingItemTicks >= 3;
    }

    public synchronized void markFireworkBoost() {
        fireworkBoostTicks = 60;
        resetVerticalSpike();
    }

    /** Warm up glide entry and preserve momentum during the exit transition. */
    public synchronized boolean updateGliding(boolean gliding) {
        return updateGliding(gliding, System.nanoTime());
    }

    synchronized boolean updateGliding(boolean gliding, long now) {
        if (gliding) {
            if (glidingSamples == 0) {
                elytraTransitionUntilNanos = Math.max(elytraTransitionUntilNanos, now + 500_000_000L);
                clearLock();
            }
            glidingSamples++;
            glideExitSamples = 8;
            return glidingSamples <= 4 || now < elytraTransitionUntilNanos;
        }
        if (glidingSamples > 0) {
            elytraTransitionUntilNanos = Math.max(elytraTransitionUntilNanos, now + 800_000_000L);
            clearLock();
        }
        glidingSamples = 0;
        if (glideExitSamples > 0) {
            glideExitSamples--;
            return true;
        }
        return now < elytraTransitionUntilNanos;
    }

    public synchronized boolean updateElytraEquipment(boolean equipped) {
        return updateElytraEquipment(equipped, System.nanoTime());
    }

    synchronized boolean updateElytraEquipment(boolean equipped, long now) {
        if (elytraEquipped != null && elytraEquipped != equipped) {
            markElytraEquipmentChange(now);
        }
        elytraEquipped = equipped;
        if (elytraChangeSamples == 0) return now < elytraTransitionUntilNanos;
        elytraChangeSamples--;
        return true;
    }

    public synchronized void markElytraEquipmentChange(long now) {
        elytraChangeSamples = 8;
        elytraTransitionUntilNanos = Math.max(elytraTransitionUntilNanos, now + 800_000_000L);
        simulationDeviation = 0;
        pendingKbTicks = 0;
        glidingSamples = 0;
        clearLock();
    }

    public synchronized boolean isElytraTransition(long now) {
        return now < elytraTransitionUntilNanos;
    }

    public synchronized boolean hasFireworkBoost() {
        return fireworkBoostTicks > 0;
    }

    public synchronized void markSelfVelocity() {
        pendingSelfVelocities = Math.min(8, pendingSelfVelocities + 1);
        selfVelocityUntilMs = System.currentTimeMillis() + 100L;
    }

    public synchronized boolean isSelfVelocityWindow(long nowMs) {
        return nowMs < selfVelocityUntilMs;
    }

    public synchronized void markPluginMotion(int ticks) {
        this.pluginMotionExemptTicks = Math.max(this.pluginMotionExemptTicks, ticks);
        this.velocityExemptTicks = Math.max(this.velocityExemptTicks, ticks);
        this.pendingKbTicks = 0;
        this.timerBalanceMs = Math.min(0.0D, this.timerBalanceMs);
        resetVerticalSpike();
    }

    public synchronized boolean isPluginMotionExempt() {
        return pluginMotionExemptTicks > 0;
    }

    public synchronized boolean consumeSelfVelocity() {
        if (pendingSelfVelocities > 0) {
            pendingSelfVelocities--;
            return true;
        }
        return false;
    }

    public synchronized void markValidLocation(Location worldRef) {
        markValidWorld(worldRef != null ? worldRef.getWorld() : null);
    }

    public synchronized void markValidWorld(World world) {
        if (isSetbackLocked(System.currentTimeMillis())) {
            return;
        }
        if (world != null) {
            this.lastValidLocation = new Location(world, this.x, this.y, this.z, this.yaw, this.pitch);
        }
    }

    public synchronized void markServerTeleport() {
        serverTeleportGraceUntilMs = Math.max(serverTeleportGraceUntilMs, System.currentTimeMillis() + 2_000L);
        resetVerticalSpike();
    }

    public synchronized void consumeServerTeleport() {
        serverTeleportGraceUntilMs = Math.max(serverTeleportGraceUntilMs, System.currentTimeMillis() + 600L);
        resetVerticalSpike();
    }

    public synchronized boolean isServerTeleportGrace(long nowMs) {
        return nowMs < serverTeleportGraceUntilMs;
    }

    public synchronized void resetVerticalSpike() {
        verticalSpikeActive = false;
        verticalSpikePackets = 0;
        verticalSpikeAbnormalUp = 0;
        verticalSpikeLastDy = 0.0D;
        verticalSpikeStartMs = 0L;
    }

    public synchronized VerticalSpikeSnapshot recordVerticalStep(double fromY, double toY, long nowMs) {
        double dy = toY - fromY;
        if (verticalSpikeActive && (nowMs - verticalSpikeStartMs > 1_500L || verticalSpikePackets > 18)) {
            resetVerticalSpike();
        }
        if (!verticalSpikeActive) {
            if (dy >= 0.90D) {
                verticalSpikeActive = true;
                verticalSpikeStartY = fromY;
                verticalSpikePeakY = toY;
                verticalSpikeLastDy = dy;
                verticalSpikePackets = 1;
                verticalSpikeAbnormalUp = 1;
                verticalSpikeStartMs = nowMs;
            } else {
                return VerticalSpikeSnapshot.NONE;
            }
        } else {
            verticalSpikePackets++;
            if (toY > verticalSpikePeakY) {
                verticalSpikePeakY = toY;
            }
            // Under vanilla gravity, consecutive upward dy must decay by at least ~0.078/tick.
            // Count only gravity-defying upward steps so legit Wind Charge/launcher arcs never trigger.
            if (dy >= 0.90D && dy > verticalSpikeLastDy - 0.04D) {
                verticalSpikeAbnormalUp++;
            }
            verticalSpikeLastDy = dy;
        }
        double upGain = verticalSpikePeakY - verticalSpikeStartY;
        double downDrop = verticalSpikePeakY - toY;
        return new VerticalSpikeSnapshot(upGain, downDrop, verticalSpikePackets, verticalSpikeAbnormalUp);
    }

    public record VerticalSpikeSnapshot(double upGain, double downDrop, int packets, int abnormalUpPackets) {
        public static final VerticalSpikeSnapshot NONE = new VerticalSpikeSnapshot(0.0D, 0.0D, 0, 0);
    }

    public boolean isInstantKickPending() { return instantKickPending; }

    public void markInstantKickPending() { instantKickPending = true; }

    public synchronized void markTeleport(Location to) {
        resetVerticalSpike();
        environmentProbeTick = Long.MIN_VALUE;
        environmentPosition = null;
        environmentWorldId = null;
        if (pendingSetbackConfirms > 0) {
            pendingSetbackConfirms--;
            return;
        }
        // Never let a server rubberband clear an active setback lock
        if (isSetbackLocked(System.currentTimeMillis())) {
            return;
        }
        this.glidingSamples = 0;
        this.elytraEquipped = null;
        this.elytraChangeSamples = 0;
        this.elytraTransitionUntilNanos = 0L;
        this.glideExitSamples = 0;
        this.previousMovementHadPosition = false;
        this.consecutivePositions = false;
        this.simulationDeviation = 0;
        this.teleportExemptTicks = 12;
        this.timerBalanceMs = -150.0D;
        this.deltaX = 0.0D;
        this.deltaY = 0.0D;
        this.deltaZ = 0.0D;
        if (to != null) {
            this.x = to.getX();
            this.y = to.getY();
            this.z = to.getZ();
            this.lastX = this.x;
            this.lastY = this.y;
            this.lastZ = this.z;
            this.lastSafeLocation = to.clone();
            this.lastValidLocation = to.clone();
        }
    }

    public synchronized boolean consumeTeleportConfirm() {
        if (pendingSetbackConfirms > 0) {
            pendingSetbackConfirms--;
            return true;
        }
        return false;
    }

    public synchronized void beginOrExtendLock(FlagContext.SetbackMode mode, Location anchor, double predictedDy) {
        long now = System.currentTimeMillis();
        boolean alreadyLocked = now < this.setbackLockUntilMs && this.activeLockMode != FlagContext.SetbackMode.NONE;
        this.setbackLockUntilMs = now + SETBACK_LOCK_MS;
        this.activeLockMode = mode;

        if (!alreadyLocked || this.lockAnchor == null) {
            this.lockAnchor = anchor != null ? anchor.clone() : (lastValidLocation != null ? lastValidLocation.clone() : lastSafeLocation);
            this.lockFallDy = Math.min(-PhysicsConstants.GRAVITY, predictedDy);
            // Allow immediate first setback teleport
            this.lastSetbackTeleportMs = 0L;
        } else if (mode == FlagContext.SetbackMode.AIR_GRAVITY) {
            this.lockFallDy = Math.max(-3.5D, (this.lockFallDy - PhysicsConstants.GRAVITY) * PhysicsConstants.VERTICAL_DRAG);
        }
    }

    public synchronized boolean isSetbackLocked(long nowMs) {
        if (nowMs < setbackLockUntilMs && activeLockMode != FlagContext.SetbackMode.NONE) {
            return true;
        }
        if (activeLockMode != FlagContext.SetbackMode.NONE) {
            activeLockMode = FlagContext.SetbackMode.NONE;
            lockAnchor = null;
        }
        return false;
    }

    public synchronized boolean canSendSetbackTeleport(long nowMs) {
        if (nowMs - lastSetbackTeleportMs < 95L) {
            return false;
        }
        lastSetbackTeleportMs = nowMs;
        return true;
    }

    private double horizontalDrift;
    private int simLastAttackTargetId = -1;
    private long simLastAttackNanos;
    private int pendingAttackSlowdownTicks;
    private double preAttackSpeed;

    /**
     * Records an attack packet for SimulationA:
     * - returns true if a DIFFERENT entity was attacked within < 42ms (MultiAura / simultaneous attack)
     * - arms the 0.6x vanilla KeepSprint slowdown check when attacking a player while sprinting/fast
     */
    public synchronized boolean recordAttackForSimulation(int targetId, long nowNanos, boolean playerLikeTarget) {
        boolean multiTarget = targetId != -1
                && simLastAttackTargetId != -1
                && targetId != simLastAttackTargetId
                && simLastAttackNanos > 0L
                && (nowNanos - simLastAttackNanos) < 42_000_000L;
        simLastAttackTargetId = targetId;
        simLastAttackNanos = nowNanos;
        double curH = horizontalSpeed();
        if (playerLikeTarget && sprinting && onGround && curH > 0.255D) {
            pendingAttackSlowdownTicks = 1;
            preAttackSpeed = curH;
        }
        return multiTarget;
    }

    public synchronized double consumeAttackSlowdown() {
        if (pendingAttackSlowdownTicks <= 0) {
            return 0.0D;
        }
        pendingAttackSlowdownTicks--;
        double h = preAttackSpeed;
        if (pendingAttackSlowdownTicks == 0) {
            preAttackSpeed = 0.0D;
        }
        return h;
    }

    public synchronized double recordHorizontalDrift(double rawExcess) {
        if (rawExcess > 0.0015D) {
            horizontalDrift = Math.min(1.0D, horizontalDrift + rawExcess);
        } else {
            horizontalDrift = Math.max(0.0D, horizontalDrift - 0.006D);
        }
        return horizontalDrift;
    }

    public synchronized void resetHorizontalDrift() {
        horizontalDrift = 0.0D;
    }

    public synchronized void markSetbackTeleport() {
        pendingSetbackConfirms = Math.min(4, pendingSetbackConfirms + 1);
        horizontalDrift = 0.0D;
    }

    /**
     * Consume an expected setback teleport so PacketCheckPipeline.onTeleport does NOT
     * grant a 2-second teleport immunity window to a player we just pulled back.
     */
    public synchronized boolean consumeSetbackTeleport(Location to) {
        if (pendingSetbackConfirms <= 0) {
            return false;
        }
        pendingSetbackConfirms--;
        if (to != null) {
            this.x = to.getX();
            this.y = to.getY();
            this.z = to.getZ();
            this.lastX = this.x;
            this.lastY = this.y;
            this.lastZ = this.z;
            this.deltaX = 0.0D;
            this.deltaZ = 0.0D;
            this.lastDeltaX = 0.0D;
            this.lastDeltaZ = 0.0D;
        }
        return true;
    }

    public synchronized void updateLockAnchor(Location loc, double nextFallDy) {
        if (loc != null) {
            this.lockAnchor = loc.clone();
            this.x = loc.getX();
            this.y = loc.getY();
            this.z = loc.getZ();
            this.lastX = this.x;
            this.lastY = this.y;
            this.lastZ = this.z;
            this.deltaX = 0.0D;
            this.deltaZ = 0.0D;
            this.deltaY = nextFallDy;
            this.lastDeltaY = nextFallDy;
            this.lockFallDy = nextFallDy;
        }
    }

    public synchronized void snapCoordinatesToAnchor() {
        if (this.lockAnchor != null) {
            this.x = this.lockAnchor.getX();
            this.y = this.lockAnchor.getY();
            this.z = this.lockAnchor.getZ();
            this.lastX = this.x;
            this.lastY = this.y;
            this.lastZ = this.z;
        }
    }

    public synchronized void clearLock() {
        this.setbackLockUntilMs = 0L;
        this.activeLockMode = FlagContext.SetbackMode.NONE;
        this.lockAnchor = null;
    }

    public synchronized FlagContext.SetbackMode activeLockMode() {
        return activeLockMode;
    }

    public synchronized Location lockAnchor() {
        return lockAnchor == null ? null : lockAnchor.clone();
    }

    public synchronized double lockFallDy() {
        return lockFallDy;
    }

    public synchronized void markExplosionKnockback() {
        this.velocityExemptTicks = Math.max(this.velocityExemptTicks, 20);
        this.timerBalanceMs = Math.min(0.0D, this.timerBalanceMs);
        this.pendingKbTicks = 0;
        resetVerticalSpike();
    }

    public synchronized void markVelocity(double vx, double vy, double vz) {
        resetVerticalSpike();
        this.velocityExemptTicks = Math.max(this.velocityExemptTicks, 18);
        this.velocityHorizontal = Math.hypot(vx, vz);
        this.velocityVertical = vy;
        // Zero/tiny velocity from freeze/stop plugins cancels pending KB instead of triggering Anti-KB
        if (this.velocityHorizontal < 0.05D && Math.abs(vy) < 0.05D) {
            this.pendingKbTicks = 0;
            this.pluginMotionExemptTicks = Math.max(this.pluginMotionExemptTicks, 18);
            return;
        }
        if (this.velocityHorizontal >= 0.18D || vy >= 0.16D) {
            this.pendingKbTicks = 8;
            this.pendingKbVx = vx;
            this.pendingKbVy = vy;
            this.pendingKbVz = vz;
            this.bestKbVertRatio = 0.0D;
            this.bestKbHorizRatio = 0.0D;
        }
    }

    /**
     * Evaluates whether the player responded to pending server knockback.
     * Returns > 0 (deficit magnitude) if the 8-tick window expired with virtually no KB response (Anti-KB).
     */
    public synchronized double tickKnockbackCheck(EnvironmentSnapshot env) {
        if (pendingKbTicks <= 0) {
            return 0.0D;
        }
        if (env.inWater() || env.inLava() || env.onClimbable() || env.inWebOrSlowBlock()
                || env.underCeiling() || env.nearWall()) {
            pendingKbTicks = 0;
            return 0.0D;
        }

        double expectedH = Math.hypot(pendingKbVx, pendingKbVz);
        if (expectedH >= 0.18D) {
            // Project actual horizontal delta onto expected KB direction
            double proj = (deltaX * pendingKbVx + deltaZ * pendingKbVz) / expectedH;
            double hRatio = Math.max(0.0D, proj / expectedH);
            if (hRatio > bestKbHorizRatio) {
                bestKbHorizRatio = hRatio;
            }
        }
        if (pendingKbVy >= 0.16D) {
            double vRatio = Math.max(0.0D, deltaY / pendingKbVy);
            if (vRatio > bestKbVertRatio) {
                bestKbVertRatio = vRatio;
            }
        }

        boolean horizOk = expectedH < 0.18D || bestKbHorizRatio >= 0.42D;
        boolean vertOk = pendingKbVy < 0.16D || bestKbVertRatio >= 0.50D;
        if (horizOk && vertOk) {
            pendingKbTicks = 0;
            return 0.0D;
        }

        pendingKbTicks--;
        if (pendingKbTicks == 0) {
            double deficit = 0.0D;
            if (!vertOk) {
                deficit = Math.max(deficit, (1.0D - bestKbVertRatio) * pendingKbVy);
            }
            if (!horizOk) {
                deficit = Math.max(deficit, (1.0D - bestKbHorizRatio) * expectedH);
            }
            return deficit;
        }
        return 0.0D;
    }

    public synchronized int tickFlowingWaterStill(boolean stillInFlow) {
        if (stillInFlow) {
            flowingWaterStillTicks++;
        } else {
            flowingWaterStillTicks = 0;
        }
        return flowingWaterStillTicks;
    }

    public synchronized int tickJesus(boolean hoveringLiquid) {
        if (hoveringLiquid) {
            jesusTicks++;
        } else {
            jesusTicks = 0;
        }
        return jesusTicks;
    }

    public synchronized long lastTotemPopMs() { return lastTotemPopMs; }
    public synchronized void markTotemPop(long nowMs) { this.lastTotemPopMs = nowMs; }

    public synchronized int lastAttackTargetId() { return lastAttackTargetId; }
    public synchronized long lastAttackTick() { return lastAttackTick; }
    private static final long SWING_MATCH_NANOS = 75_000_000L;
    private static final long COMBAT_SWING_NANOS = 2_000_000_000L;
    private long lastProfileAttack = Long.MIN_VALUE;
    private long pendingProfileSwing;
    private boolean unmatchedProfileAttack;
    private boolean profileSwingPending;
    private long matchedProfileSwings;
    private long missedProfileSwings;

    public synchronized void recordProfileCombat(PacketFrame frame) {
        long now = frame.timestampNanos();
        finishProfileSwing(now);
        if (frame.kind() == PacketFrame.Kind.ATTACK) {
            lastProfileAttack = now;
            unmatchedProfileAttack = !profileSwingPending;
            if (profileSwingPending) {
                matchedProfileSwings++;
                profileSwingPending = false;
            }
        } else if (lastProfileAttack != Long.MIN_VALUE && now - lastProfileAttack <= COMBAT_SWING_NANOS) {
            if (unmatchedProfileAttack && now - lastProfileAttack <= SWING_MATCH_NANOS) {
                matchedProfileSwings++;
                unmatchedProfileAttack = false;
            } else {
                if (profileSwingPending) missedProfileSwings++;
                pendingProfileSwing = now;
                profileSwingPending = true;
            }
        }
    }

    private void finishProfileSwing(long now) {
        if (profileSwingPending && now - pendingProfileSwing > SWING_MATCH_NANOS) {
            missedProfileSwings++;
            profileSwingPending = false;
        }
    }

    public synchronized double profileMissRate() {
        finishProfileSwing(System.nanoTime());
        long swings = matchedProfileSwings + missedProfileSwings;
        return swings == 0 ? Double.NaN : (double) missedProfileSwings / swings;
    }

    public synchronized void recordAttackTarget(int entityId, long tick) {
        this.lastAttackTargetId = entityId;
        this.lastAttackTick = tick;
    }

    public synchronized boolean isExemptMovement() {
        return !initialized || teleportExemptTicks > 0 || velocityExemptTicks > 0
                || pluginMotionExemptTicks > 0 || joinExemptTicks > 0;
    }

    public synchronized double horizontalSpeed() { return Math.hypot(deltaX, deltaZ); }
    public synchronized double lastHorizontalSpeed() { return Math.hypot(lastDeltaX, lastDeltaZ); }
    public EnvironmentSnapshot environment() { return environment; }
    public synchronized int iceTicks() { return iceTicks; }
    public synchronized int liquidTicks() { return liquidTicks; }
    public synchronized int climbTicks() { return climbTicks; }
    public synchronized int ceilingTicks() { return ceilingTicks; }
    public synchronized int stairsTicks() { return stairsTicks; }

    public synchronized double x() { return x; }
    public synchronized double y() { return y; }
    public synchronized double z() { return z; }
    public synchronized double lastX() { return lastX; }
    public synchronized double lastY() { return lastY; }
    public synchronized double lastZ() { return lastZ; }
    public synchronized double deltaX() { return deltaX; }
    public synchronized double deltaY() { return deltaY; }
    public synchronized double deltaZ() { return deltaZ; }
    public synchronized double lastDeltaX() { return lastDeltaX; }
    public synchronized double lastDeltaY() { return lastDeltaY; }
    public synchronized double lastDeltaZ() { return lastDeltaZ; }
    public synchronized float yaw() { return yaw; }
    public synchronized float pitch() { return pitch; }
    public synchronized float lastYaw() { return lastYaw; }
    public synchronized float lastPitch() { return lastPitch; }
    public synchronized boolean onGround() { return onGround; }
    public synchronized boolean lastOnGround() { return lastOnGround; }
    public synchronized int groundTicks() { return groundTicks; }
    public synchronized int airTicks() { return airTicks; }
    public synchronized boolean sprinting() { return sprinting; }
    public synchronized void sprinting(boolean value) { this.sprinting = value; }
    public synchronized boolean sneaking() { return sneaking; }
    public synchronized void sneaking(boolean value) { this.sneaking = value; }
    public synchronized int lastHeldSlot() { return lastHeldSlot; }
    public synchronized void lastHeldSlot(int slot) { this.lastHeldSlot = slot; }
    public synchronized boolean swungSinceFlying() { return swungSinceFlying; }
    public synchronized void swungSinceFlying(boolean value) { this.swungSinceFlying = value; }
    public synchronized boolean attackedSinceFlying() { return attackedSinceFlying; }
    public synchronized void attackedSinceFlying(boolean value) { this.attackedSinceFlying = value; }
    public synchronized long lastFlyingTick() { return lastFlyingTick; }
    public synchronized int flyingPacketsThisTick() { return flyingPacketsThisTick; }
    public synchronized long lastFlyingNanos() { return lastFlyingNanos; }
    public synchronized double velocityHorizontal() { return velocityHorizontal; }
    public synchronized double velocityVertical() { return velocityVertical; }
    public synchronized Location lastSafeLocation() { return lastSafeLocation == null ? null : lastSafeLocation.clone(); }
    public synchronized Location lastValidLocation() { return lastValidLocation == null ? null : lastValidLocation.clone(); }
}
