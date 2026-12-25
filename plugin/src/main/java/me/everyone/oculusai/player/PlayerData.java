package me.everyone.oculusai.player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import me.everyone.oculusai.detection.sample.AttackMoment;
import me.everyone.oculusai.detection.feature.FeatureSchemas;
import me.everyone.oculusai.detection.aim.AimGeometry;
import me.everyone.oculusai.detection.sample.RotationSample;
import me.everyone.oculusai.detection.stats.MedianWindow;
import me.everyone.oculusai.detection.stats.RunningStats;
import me.everyone.oculusai.detection.stats.SuspicionBuffer;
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
    private volatile boolean hasLastRotation;
    private volatile int lastTargetId = -1;
    private volatile double lastTargetBearing = Double.NaN;
    private final Deque<Double> gcdPitchDeltas = new ArrayDeque<>();
    private volatile double estimatedGcd = Double.NaN;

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
    private volatile int collectingTicks;

    private volatile boolean recording;
    private volatile String recordingLabel;
    private final List<double[]> recorded = new ArrayList<>();
    private final List<double[]> recordedTicks = new ArrayList<>();
    private final me.everyone.oculusai.detection.crystal.CrystalTimeline crystal =
            new me.everyone.oculusai.detection.crystal.CrystalTimeline();
    private volatile double hitsProbability;
    private final Deque<Double> hitsHistory = new ArrayDeque<>();
    private volatile double aimDisplayProbability = Double.NaN;
    private volatile double aimEvidence;
    private volatile double hitsEvidence;
    private final List<String> recordedNames = new ArrayList<>();

    private final Object tickLock = new Object();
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
    private volatile boolean snapshotGliding;
    private volatile boolean snapshotSprinting;
    private volatile float snapshotFallDistance;
    private volatile boolean snapshotCritBlocked;
    private volatile boolean lastPacketOnGround = true;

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




    public double hitsProbability() {
        return hitsProbability;
    }

    public void hitsProbability(double value) {
        this.hitsProbability = value;
        if (Double.isFinite(value)) {
            synchronized (hitsHistory) {
                hitsHistory.addLast(value);
                if (hitsHistory.size() > MAX_READINGS) {
                    hitsHistory.removeFirst();
                }
            }
        }
    }

    public List<Double> hitsHistory() {
        synchronized (hitsHistory) {
            return List.copyOf(hitsHistory);
        }
    }

    public double aimDisplayProbability() {
        return aimDisplayProbability;
    }

    public void aimDisplayProbability(double value) {
        this.aimDisplayProbability = value;
    }

    public double aimEvidence() {
        return aimEvidence;
    }

    public double hitsEvidence() {
        return hitsEvidence;
    }

    public void combatEvidence(double aimEv, double hitsEv) {
        this.aimEvidence = aimEv;
        this.hitsEvidence = hitsEv;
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
        boolean teleported = consumeTeleport();
        double dyaw = hasLastRotation && !teleported ? AimGeometry.wrapDegrees(yaw - lastYaw) : 0.0D;
        double dpitch = hasLastRotation && !teleported ? (pitch - lastPitch) : 0.0D;
        lastYaw = yaw;
        lastPitch = pitch;
        hasLastRotation = true;

        double targetAngularVel = Double.NaN;
        if (!teleported && aim.targetId() >= 0 && aim.targetId() == lastTargetId
                && Double.isFinite(aim.targetBearing()) && Double.isFinite(lastTargetBearing)) {
            targetAngularVel = AimGeometry.wrapDegrees(aim.targetBearing() - lastTargetBearing);
        }
        lastTargetId = aim.targetId();
        lastTargetBearing = aim.targetBearing();

        double gcdResidual = Double.NaN;
        if (!teleported) {
            gcdResidual = updateAndMeasureGcd(Math.abs(dyaw), Math.abs(dpitch));
        }

        boolean attacked;
        double aimErr;
        AttackMoment moment;
        boolean swung;
        synchronized (tickLock) {
            attacked = attackedThisTick;
            aimErr = aimErrorThisTick;
            moment = momentThisTick;
            swung = swungEmptyThisTick;
            attackedThisTick = false;
            aimErrorThisTick = Double.NaN;
            momentThisTick = null;
            swungEmptyThisTick = false;
        }
        ticksSinceAttack = attacked ? 0
                : (ticksSinceAttack >= 255 ? 255 : ticksSinceAttack + 1);

        long now = System.nanoTime();
        long previous = lastSampleAtNanos;
        long since = previous == 0L ? 50L : TimeUnit.NANOSECONDS.toMillis(Math.max(0L, now - previous));

        RotationSample sample = new RotationSample(yaw, pitch, attacked,
                aimErr, teleported, ticksSinceAttack, moment,
                aim.centreAngle(), aim.edgeAngle(), aim.distance(),
                aim.targetId(), aim.targetsNear(),
                swung, onGround, sprintingNow, aim.speed(), since,
                aim.signedYawError(), aim.signedPitchError(),
                targetAngularVel, gcdResidual);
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
            hasLastRotation = false;
            lastTargetId = -1;
            lastTargetBearing = Double.NaN;
            gcdPitchDeltas.clear();
            estimatedGcd = Double.NaN;
        }
        crystal.reset();
    }

    private double updateAndMeasureGcd(double absDyaw, double absDpitch) {
        double gcd;
        synchronized (gcdPitchDeltas) {
            if (absDpitch >= 0.015D && absDpitch <= 20.0D) {
                gcdPitchDeltas.addLast(absDpitch);
                while (gcdPitchDeltas.size() > 24) {
                    gcdPitchDeltas.pollFirst();
                }
                if (gcdPitchDeltas.size() >= 6) {
                    double[] arr = new double[gcdPitchDeltas.size()];
                    int idx = 0;
                    for (double v : gcdPitchDeltas) {
                        arr[idx++] = v;
                    }
                    double[] pairs = new double[arr.length - 1];
                    int count = 0;
                    for (int i = 1; i < arr.length; i++) {
                        double g = approxGcd(arr[i - 1], arr[i]);
                        if (g >= 0.005D && g <= 2.0D) {
                            pairs[count++] = g;
                        }
                    }
                    if (count >= 3) {
                        java.util.Arrays.sort(pairs, 0, count);
                        estimatedGcd = pairs[count / 2];
                    }
                }
            }
            gcd = estimatedGcd;
        }
        if (!Double.isFinite(gcd) || gcd < 0.005D) {
            return Double.NaN;
        }
        if (absDyaw < 0.015D && absDpitch < 0.015D) {
            return Double.NaN;
        }
        double resYaw = absDyaw >= 0.015D ? normalizedRemainder(absDyaw, gcd) : 0.0D;
        double resPitch = absDpitch >= 0.015D ? normalizedRemainder(absDpitch, gcd) : 0.0D;
        return Math.max(resYaw, resPitch);
    }

    private static double approxGcd(double a, double b) {
        double x = Math.max(a, b);
        double y = Math.min(a, b);
        for (int i = 0; i < 16 && y > 0.005D; i++) {
            double rem = x % y;
            x = y;
            y = rem;
        }
        return x;
    }

    private static double normalizedRemainder(double delta, double gcd) {
        double ratio = delta / gcd;
        return Math.abs(ratio - Math.rint(ratio));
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

    public void updateEntitySnapshot(boolean gliding, boolean sprintingNow,
                                     float fallDistance, boolean critBlocked) {
        this.snapshotGliding = gliding;
        this.snapshotSprinting = sprintingNow;
        this.snapshotFallDistance = fallDistance;
        this.snapshotCritBlocked = critBlocked;
    }

    public boolean snapshotGliding() {
        return snapshotGliding;
    }

    public boolean snapshotSprinting() {
        return snapshotSprinting;
    }

    public float snapshotFallDistance() {
        return snapshotFallDistance;
    }

    public boolean snapshotCritBlocked() {
        return snapshotCritBlocked;
    }

    public boolean lastPacketOnGround() {
        return lastPacketOnGround;
    }

    public void notePacketOnGround(boolean onGround) {
        this.lastPacketOnGround = onGround;
    }

    public void noteEmptySwing() {
        synchronized (tickLock) {
            if (!attackedThisTick) {
                swungEmptyThisTick = true;
            }
        }
    }

    public void markAttack(double aimError) {
        markAttack(aimError, 0.0F, true, false, false);
    }

    public void markAttack(double aimError, float fallDistance, boolean onGround,
                           boolean sprinting, boolean critBlocked) {
        long now = System.currentTimeMillis();
        long interval = lastAttackMs == 0L ? -1L : Math.max(0L, now - lastAttackMs);
        AttackMoment moment = new AttackMoment(aimError, fallDistance, airTicks(),
                onGround, sprinting, critBlocked, interval, sprintDroppedTicks());
        synchronized (tickLock) {
            attackedThisTick = true;
            aimErrorThisTick = aimError;
            momentThisTick = moment;
        }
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

    private record AnalysisFailure(String reason, long at) {}
    private volatile AnalysisFailure analysisFailure;
    private volatile AnalysisFailure analysisWaiting;

    public void analysisWaiting(String reason) {
        analysisWaiting = reason == null ? null : new AnalysisFailure(reason, System.currentTimeMillis());
    }

    public String analysisWaiting(long combatMs) {
        AnalysisFailure waiting = analysisWaiting;
        return waiting != null && inCombat(combatMs) && System.currentTimeMillis() - waiting.at() <= combatMs
                ? waiting.reason() : null;
    }

    public void analysisFailure(String reason) {
        analysisFailure = reason == null ? null : new AnalysisFailure(reason, System.currentTimeMillis());
    }

    public String analysisFailure(long combatMs) {
        AnalysisFailure failure = analysisFailure;
        return failure != null && inCombat(combatMs) && System.currentTimeMillis() - failure.at() <= combatMs
                ? failure.reason() : null;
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
        applyProbability(SuspicionBuffer.LINEAR, value, suspicion, gain, decay, leak, max, maxStep);
    }

    public void applyProbability(String mode, double value, double suspicion, double gain, double decay,
                                 double leak, double max, double maxStep) {
        double prev = buffer;
        double next = SuspicionBuffer.add(mode, prev, value, suspicion, gain, decay, leak, max, maxStep);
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

    public void restoreReadings(List<Reading> saved) {
        if (saved == null || saved.isEmpty()) {
            return;
        }
        synchronized (readings) {
            readings.clear();
            int start = Math.max(0, saved.size() - MAX_READINGS);
            for (int i = start; i < saved.size(); i++) {
                Reading r = saved.get(i);
                if (r != null && Double.isFinite(r.probability())) {
                    readings.addLast(r);
                }
            }
            Reading last = readings.peekLast();
            if (last != null) {
                probability = last.probability();
                lastProbabilityMs = last.capturedAt();
                if (last.modelId() != null && !last.modelId().isBlank()) {
                    aimModelId = last.modelId();
                }
                windowsAnalysed = Math.max(windowsAnalysed, readings.size());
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

    public boolean isWarmingAim() {
        return aimWarmupRemaining > 0;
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
