package me.everyone.oculusai.util.player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import me.everyone.oculusai.detection.AttackMoment;
import me.everyone.oculusai.detection.FeatureSchemas;
import me.everyone.oculusai.detection.AimGeometry;
import me.everyone.oculusai.detection.RotationSample;
import me.everyone.oculusai.detection.MedianWindow;
import me.everyone.oculusai.detection.RunningStats;
import me.everyone.oculusai.detection.SuspicionBuffer;
import org.bukkit.entity.Player;

public final class PlayerData {

    private static final int MAX_HISTORY = 40;
    private static final int MAX_ATTACK_HISTORY = 40;
    private static final int MAX_READINGS = 240;
    private static final int MAX_SCALE_HISTORY = 300;
    private static final int MIN_SCALE_HISTORY = 20;

    public record Reading(long capturedAt, double probability, double buffer, String modelId) {
        public Reading(long capturedAt, double probability, double buffer) {
            this(capturedAt, probability, buffer, "");
        }
    }

    private final UUID uuid;
    private final long sessionStartedAt = System.currentTimeMillis();
    private final List<Double> topProbabilities = new ArrayList<>(3);
    private final Deque<Integer> sensitivitySamples = new ArrayDeque<>();
    private volatile String name;
    private volatile Player player;
    private volatile int entityId;

    private volatile float lastYaw;
    private volatile float lastPitch;

    private final Deque<RotationSample> window = new ArrayDeque<>();
    private final Deque<Double> bufferHistory = new ArrayDeque<>();
    private volatile MedianWindow probabilitySmoothing;
    private final Deque<Reading> readings = new ArrayDeque<>();

    private final Deque<Double> scaleHistory = new ArrayDeque<>();
    private final Deque<AttackMoment> attackHistory = new ArrayDeque<>();
    private final RunningStats running;
    private volatile double buffer;
    private volatile int bufferTrend;
    private volatile double probability;
    private volatile double rawProbability;
    private volatile long lastProbabilityMs;
    private volatile long lastAttackMs;
    private static final int AIM_WARMUP_WINDOWS = 4;
    private int aimWarmupRemaining = AIM_WARMUP_WINDOWS;
    private volatile UUID aimCombatId;
    private volatile UUID aimDiagnosticId;
    private volatile String aimModelId = "";
    private volatile int windowsAnalysed;
    public record AimDiagnostic(long at, String stage) {}
    private volatile AimDiagnostic aimDiagnostic;

    public void noteAimStage(String stage) {
        aimDiagnostic = new AimDiagnostic(System.currentTimeMillis(), stage);
    }

    public AimDiagnostic aimDiagnostic() {
        return aimDiagnostic;
    }

    public int aimSampleCount() {
        synchronized (window) {
            return window.size();
        }
    }
    private volatile int collectingTicks;

    private volatile boolean recording;
    private volatile String recordingLabel;
    private final List<double[]> recorded = new ArrayList<>();
    private final List<double[]> recordedTicks = new ArrayList<>();
    private final me.everyone.oculusai.detection.crystal.CrystalTimeline crystal =
            new me.everyone.oculusai.detection.crystal.CrystalTimeline();
    private final me.everyone.oculusai.check.engine.CheckState checkState =
            new me.everyone.oculusai.check.engine.CheckState();
    private volatile me.everyone.oculusai.detection.sentinel.SentinelVerdict sentinelVerdict;
    private volatile double hitsProbability;
    private final List<String> recordedNames = new ArrayList<>();

    private volatile boolean attackedThisTick;
    private volatile double aimErrorThisTick = Double.NaN;
    private volatile AttackMoment momentThisTick;
    private volatile boolean teleportPending;
    private volatile int ticksSinceAttack = 255;
    private volatile boolean swungEmptyThisTick;
    private volatile long lastSampleAtNanos;
    private volatile long airborneSinceMs;
    private volatile long sprintDroppedAtMs;
    private volatile boolean sprinting;

    public PlayerData(Player player) {
        this(player, 0, 1);
    }

    public PlayerData(Player player, int runningHorizon) {
        this(player, runningHorizon, 1);
    }

    public PlayerData(Player player, int runningHorizon, int smoothWindows) {
        this.uuid = player.getUniqueId();
        this.running = new RunningStats(FeatureSchemas.AIM, runningHorizon);
        this.probabilitySmoothing = new MedianWindow(smoothWindows);
        bind(player);
    }

    public void bind(Player player) {
        this.name = player.getName();
        this.player = player;
        this.entityId = player.getEntityId();
        this.lastYaw = player.getLocation().getYaw();
        this.lastPitch = player.getLocation().getPitch();
    }

    public int entityId() {
        return entityId;
    }

    public me.everyone.oculusai.check.engine.CheckState checkState() {
        return checkState;
    }

    public me.everyone.oculusai.detection.sentinel.SentinelVerdict sentinelVerdict() {
        return sentinelVerdict;
    }

    public void sentinelVerdict(me.everyone.oculusai.detection.sentinel.SentinelVerdict verdict) {
        this.sentinelVerdict = verdict;
    }

    public double hitsProbability() {
        return hitsProbability;
    }

    public void hitsProbability(double value) {
        this.hitsProbability = value;
    }

    public void smoothWindows(int smoothWindows) {
        int size = Math.max(1, smoothWindows);
        if (probabilitySmoothing.size() != size) {
            probabilitySmoothing = new MedianWindow(size);
        }
    }

    public float lastYaw() {
        return lastYaw;
    }

    public float lastPitch() {
        return lastPitch;
    }

    public void noteTeleport() {
        teleportPending = true;
    }

    public void noteTeleportIfMoved(float yaw, float pitch) {
        if (Math.abs(yaw - lastYaw) > 0.001F || Math.abs(pitch - lastPitch) > 0.001F) {
            teleportPending = true;
        }
    }

    private boolean consumeTeleport() {
        if (!teleportPending) {
            return false;
        }
        teleportPending = false;
        return true;
    }

    public int windowSampleCount() {
        return collectingTicks;
    }

    public void resetCollectingTicks() {
        collectingTicks = 0;
    }

    public void addSample(float yaw, float pitch, int windowSize) {
        addSample(yaw, pitch, windowSize, AimGeometry.TickAim.NONE, true, false);
    }

    public void addSample(float yaw, float pitch, int windowSize,
                          AimGeometry.TickAim aim, boolean onGround, boolean sprintingNow) {
        lastYaw = yaw;
        lastPitch = pitch;

        boolean attacked = attackedThisTick;
        ticksSinceAttack = attacked ? 0
                : (ticksSinceAttack >= 255 ? 255 : ticksSinceAttack + 1);

        long now = System.nanoTime();
        long previous = lastSampleAtNanos;
        long since = previous == 0L ? 50L : TimeUnit.NANOSECONDS.toMillis(Math.max(0L, now - previous));

        boolean swung = swungEmptyThisTick;
        swungEmptyThisTick = false;

        RotationSample sample = new RotationSample(yaw, pitch, attacked,
                aimErrorThisTick, consumeTeleport(), ticksSinceAttack, momentThisTick,
                aim.centreAngle(), aim.edgeAngle(), aim.distance(),
                aim.targetId(), aim.targetsNear(),
                swung, onGround, sprintingNow, aim.speed(), since);
        attackedThisTick = false;
        aimErrorThisTick = Double.NaN;
        momentThisTick = null;
        crystal.onTick(sample);

        synchronized (window) {
            window.addLast(sample);
            lastSampleAtNanos = now;
            collectingTicks = (collectingTicks >= windowSize) ? 1 : (collectingTicks + 1);
            int maxCapacity = Math.max(windowSize, 64);
            while (window.size() > maxCapacity) {
                window.pollFirst();
            }
        }
    }

    public int windowSize() {
        synchronized (window) {
            return window.size();
        }
    }

    public long msSinceAttack() {
        return lastAttackMs == 0L ? -1L : System.currentTimeMillis() - lastAttackMs;
    }

    public List<RotationSample> snapshotWindow(int windowSize) {
        synchronized (window) {
            int size = window.size();
            if (size < windowSize) {
                return null;
            }
            if (size == windowSize) {
                return List.copyOf(window);
            }
            List<RotationSample> all = new ArrayList<>(window);
            return List.copyOf(all.subList(size - windowSize, size));
        }
    }

    public boolean aimSamplesStale(long maxAgeMs) {
        long last = lastSampleAtNanos;
        return last == 0L || System.nanoTime() - last >= TimeUnit.MILLISECONDS.toNanos(maxAgeMs);
    }

    public void clearWindow() {
        synchronized (window) {
            window.clear();
            lastSampleAtNanos = 0L;
        }
        crystal.reset();
    }

    public me.everyone.oculusai.detection.crystal.CrystalTimeline crystal() {
        return crystal;
    }

    public void noteSprint(boolean nowSprinting) {
        if (sprinting && !nowSprinting) {
            sprintDroppedAtMs = System.currentTimeMillis();
        }
        sprinting = nowSprinting;
    }

    public int sprintDroppedTicks() {
        if (sprintDroppedAtMs == 0L) {
            return -1;
        }
        long elapsed = System.currentTimeMillis() - sprintDroppedAtMs;
        return elapsed > 1000L ? -1 : (int) (elapsed / 50L);
    }

    public void noteGround(boolean onGround) {
        if (onGround) {
            airborneSinceMs = 0L;
        } else if (airborneSinceMs == 0L) {
            airborneSinceMs = System.currentTimeMillis();
        }
    }

    public int airTicks() {
        if (airborneSinceMs == 0L) {
            return 0;
        }
        long elapsed = System.currentTimeMillis() - airborneSinceMs;
        return (int) Math.min(1200L, Math.max(0L, elapsed / 50L));
    }

    public void noteEmptySwing() {
        if (!attackedThisTick) {
            swungEmptyThisTick = true;
        }
    }

    public void markAttack(double aimError) {
        markAttack(aimError, 0.0F, true, false, false);
    }

    public void markAttack(double aimError, float fallDistance, boolean onGround,
                           boolean sprinting, boolean critBlocked) {
        attackedThisTick = true;
        aimErrorThisTick = aimError;
        long now = System.currentTimeMillis();
        long interval = lastAttackMs == 0L ? -1L : Math.max(0L, now - lastAttackMs);
        AttackMoment moment = new AttackMoment(aimError, fallDistance, airTicks(),
                onGround, sprinting, critBlocked, interval, sprintDroppedTicks());
        momentThisTick = moment;
        lastAttackMs = now;
        synchronized (attackHistory) {
            attackHistory.addLast(moment);
            while (attackHistory.size() > MAX_ATTACK_HISTORY) {
                attackHistory.pollFirst();
            }
        }
    }

    public RunningStats running() {
        return running;
    }

    public List<AttackMoment> attackHistory() {
        synchronized (attackHistory) {
            return List.copyOf(attackHistory);
        }
    }

    public boolean inCombat(long combatMs) {
        return inCombat(System.currentTimeMillis(), combatMs);
    }

    public boolean inCombat(long now, long combatMs) {
        return now - lastAttackMs <= combatMs;
    }

    public boolean analysing(long staleMs) {
        return windowsAnalysed > 0
                && System.currentTimeMillis() - lastProbabilityMs <= staleMs;
    }

    public boolean idle(long staleMs) {
        return lastProbabilityMs > 0L
                && System.currentTimeMillis() - lastProbabilityMs > staleMs;
    }

    public double smooth(double value) {
        return probabilitySmoothing.add(value);
    }

    public void applyProbability(double value, double suspicion, double gain, double decay,
                                 double leak, double max, double maxStep) {
        double prev = buffer;
        double next = SuspicionBuffer.add(prev, value, suspicion, gain, decay, leak, max, maxStep);
        if (next > prev + 0.001D || (next >= max - 0.001D && value >= suspicion)) {
            bufferTrend = 1;
        } else if (next < prev - 0.001D) {
            bufferTrend = -1;
        } else {
            bufferTrend = 0;
        }
        buffer = next;
        rememberBuffer();
        observeAimProbability(value);
    }

    public void relaxAimBuffer(double leak) {
        double prev = buffer;
        double fraction = Double.isFinite(leak) ? Math.max(0.0D, Math.min(leak, 0.1D)) : 0.0D;
        double next = prev * (1.0D - fraction);
        if (next < prev - 0.001D) {
            bufferTrend = -1;
        }
        buffer = next;
        rememberBuffer();
    }

    private void rememberBuffer() {
        synchronized (bufferHistory) {
            bufferHistory.addLast(buffer);
            while (bufferHistory.size() > MAX_HISTORY) {
                bufferHistory.pollFirst();
            }
        }
    }

    public void observeAimProbability(double value) {
        observeAimProbability(value, aimModelId);
    }

    public void observeAimProbability(double value, String modelId) {
        long now = System.currentTimeMillis();
        probability = value;
        lastProbabilityMs = now;
        windowsAnalysed++;
        synchronized (readings) {
            readings.addLast(new Reading(now, value, buffer, modelId));
            while (readings.size() > MAX_READINGS) {
                readings.pollFirst();
            }
        }
    }

    public void recordScale(double scale) {
        if (scale <= 0.0D) {
            return;
        }
        synchronized (scaleHistory) {
            scaleHistory.addLast(scale);
            while (scaleHistory.size() > MAX_SCALE_HISTORY) {
                scaleHistory.pollFirst();
            }
        }
    }

    public double baselineScale() {
        List<Double> sorted;
        synchronized (scaleHistory) {
            if (scaleHistory.size() < MIN_SCALE_HISTORY) {
                return 0.0D;
            }
            sorted = new ArrayList<>(scaleHistory);
        }
        Collections.sort(sorted);
        int middle = sorted.size() / 2;
        return sorted.size() % 2 == 1
                ? sorted.get(middle)
                : (sorted.get(middle - 1) + sorted.get(middle)) / 2.0D;
    }

    public List<Double> bufferHistory() {
        synchronized (bufferHistory) {
            return List.copyOf(bufferHistory);
        }
    }

    public List<Reading> readings() {
        synchronized (readings) {
            return List.copyOf(readings);
        }
    }

    public Reading latestReading() {
        synchronized (readings) {
            return readings.peekLast();
        }
    }

    public void recording(boolean value, String label) {
        recording = value;
        recordingLabel = value ? label : null;
        if (!value) {
            return;
        }
        synchronized (recorded) {
            recorded.clear();
            recordedTicks.clear();
            recordedContext.clear();
            recordedNames.clear();
        }
    }

    public boolean recording() {
        return recording;
    }

    public String recordingLabel() {
        return recordingLabel;
    }

    private final List<double[]> recordedContext = new ArrayList<>();
    private volatile int recordedEpoch;

    public int record(List<String> names, double[] values) {
        return record(names, values, null, Double.NaN, Double.NaN);
    }

    public int record(List<String> names, double[] values, double[] ticks) {
        return record(names, values, ticks, Double.NaN, Double.NaN);
    }

    public int record(List<String> names, double[] values, double[] ticks,
                      double probability, double buffer) {
        synchronized (recorded) {
            if (recordedNames.isEmpty()) {
                recordedNames.addAll(names);
            }
            recorded.add(values);
            recordedTicks.add(ticks == null ? new double[0] : ticks);
            recordedContext.add(new double[]{probability, buffer});
            return recorded.size() - 1;
        }
    }

    public List<double[]> recordedTicks() {
        synchronized (recorded) {
            return new ArrayList<>(recordedTicks);
        }
    }

    public int recordedEpoch() {
        return recordedEpoch;
    }

    public void scoreRecorded(int epoch, int index, double probability, double buffer) {
        if (index < 0) {
            return;
        }
        synchronized (recorded) {
            if (epoch != recordedEpoch || index >= recordedContext.size()) {
                return;
            }
            recordedContext.set(index, new double[]{probability, buffer});
        }
    }

    public List<double[]> recordedContext() {
        synchronized (recorded) {
            return List.copyOf(recordedContext);
        }
    }

    public List<double[]> recordedSamples() {
        synchronized (recorded) {
            return List.copyOf(recorded);
        }
    }

    public List<String> recordedFeatureNames() {
        synchronized (recorded) {
            return List.copyOf(recordedNames);
        }
    }

    public int recordedCount() {
        synchronized (recorded) {
            return recorded.size();
        }
    }

    public void clearRecorded() {
        synchronized (recorded) {
            recorded.clear();
            recordedTicks.clear();
            recordedContext.clear();
            recordedNames.clear();
            recordedEpoch++;
        }
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public Player player() {
        return player;
    }

    public double buffer() {
        return buffer;
    }

    public boolean bufferRising() {
        return bufferTrend > 0;
    }

    public boolean bufferFalling() {
        return bufferTrend < 0;
    }

    public double probability() {
        return probability;
    }

    public void rawProbability(double value) {
        rawProbability = value;
        if (Double.isFinite(value) && value >= 0 && value <= 1) {
            synchronized (topProbabilities) {
                topProbabilities.add(value);
                topProbabilities.sort(Collections.reverseOrder());
                if (topProbabilities.size() > 3) {
                    topProbabilities.remove(3);
                }
            }
        }
    }

    public long sessionStartedAt() {
        return sessionStartedAt;
    }

    public List<Double> topProbabilities() {
        synchronized (topProbabilities) {
            return List.copyOf(topProbabilities);
        }
    }

    public void sampleSensitivity(double rotationStep, double error) {
        if (!Double.isFinite(rotationStep) || !(error <= 0.025D)
                || rotationStep < 0.0095D || rotationStep > 0.615D) {
            return;
        }
        int percent = (int) Math.round(200 * (Math.cbrt(rotationStep / 1.2D) - 0.2D) / 0.6D);
        synchronized (sensitivitySamples) {
            sensitivitySamples.addLast(percent);
            if (sensitivitySamples.size() > 12) {
                sensitivitySamples.removeFirst();
            }
        }
    }

    public int estimatedSensitivity() {
        synchronized (sensitivitySamples) {
            if (sensitivitySamples.size() < 5) {
                return -1;
            }
            var sorted = sensitivitySamples.stream().sorted().toList();
            int median = sorted.get(sorted.size() / 2);
            long similar = sorted.stream().filter(value -> Math.abs(value - median) <= 2).count();
            return similar >= 5 && similar * 4 >= sorted.size() * 3 ? median : -1;
        }
    }

    public double rawProbability() {
        return rawProbability;
    }

    public double displayProbability(boolean raw) {
        if (lastProbabilityMs == 0L) {
            return Double.NaN;
        }
        return raw ? rawProbability : probability;
    }

    public boolean warmingAim() {
        if (aimWarmupRemaining == 0) {
            return false;
        }
        aimWarmupRemaining--;
        return true;
    }

    public boolean observeAimWarmup(double value) {
        if (!warmingAim()) {
            return false;
        }
        observeAimProbability(value);
        return true;
    }

    public long lastProbabilityMs() {
        return lastProbabilityMs;
    }

    public int windowsAnalysed() {
        return windowsAnalysed;
    }

    public boolean worthKeeping() {
        return windowsAnalysed > 0
                || buffer > 0.0D
                || probability > 0.0D
                || recordedCount() > 0;
    }

    public UUID aimCombatId() {
        return aimCombatId;
    }

    public UUID aimDiagnosticId() {
        return aimDiagnosticId;
    }

    public boolean aimTimingUnstable() {
        return aimDiagnosticId != null;
    }

    public void setAimTimingUnstable(boolean unstable) {
        if (unstable == aimTimingUnstable()) {
            return;
        }
        aimDiagnosticId = unstable ? UUID.randomUUID() : null;
        if (unstable) {
            aimCombatId = null;
            aimWarmupRemaining = AIM_WARMUP_WINDOWS;
            probabilitySmoothing.reset();
        }
    }

    public UUID beginAimCombat() {
        if (aimCombatId == null) {
            aimCombatId = UUID.randomUUID();
        }
        return aimCombatId;
    }

    public void resetBuffer() {
        crystal.resetBuffer();
        resetAimBuffer();
    }

    public void resetAimBuffer() {
        aimCombatId = null;
        aimDiagnosticId = null;
        aimModelId = "";
        bufferTrend = 0;
        resetAimEvidence();
    }

    public String aimModelId() {
        return aimModelId;
    }

    public boolean useAimModel(String modelId) {
        if (modelId.isEmpty() || modelId.equals(aimModelId)) {
            return false;
        }
        boolean changed = !aimModelId.isEmpty();
        aimModelId = modelId;
        if (changed) {
            resetAimEvidence();
        }
        return changed;
    }

    private void resetAimEvidence() {
        aimWarmupRemaining = AIM_WARMUP_WINDOWS;
        lastProbabilityMs = 0L;
        probability = 0.0D;
        rawProbability = 0.0D;
        buffer = 0.0D;
        probabilitySmoothing.reset();
        synchronized (bufferHistory) {
            bufferHistory.clear();
        }
    }

    public void resetAfterDeath() {
        clearWindow();
        resetBuffer();
        probability = 0.0D;
        rawProbability = 0.0D;
        lastProbabilityMs = 0L;
        lastAttackMs = 0L;
        windowsAnalysed = 0;
        attackedThisTick = false;
        aimErrorThisTick = Double.NaN;
        momentThisTick = null;
        airborneSinceMs = 0L;
        sprintDroppedAtMs = 0L;
        sprinting = false;
        synchronized (attackHistory) {
            attackHistory.clear();
        }
    }
}
