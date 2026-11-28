package me.everyone.oculusai.player;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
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

    public record Reading(long capturedAt, double probability, double buffer) {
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
    private volatile double probability;
    /** The model's answer before smoothing or the buffer. /oai math shows this
     *  instead of {@link #probability}, which stays smoothed. */
    private volatile double rawProbability;
    private volatile long lastProbabilityMs;
    private volatile long lastAttackMs;
    // A six-window model has a complete history on its sixth prediction.
    private static final int AIM_WARMUP_WINDOWS = 5;
    private int aimWarmupRemaining = AIM_WARMUP_WINDOWS;
    private volatile UUID aimCombatId;
    private volatile String aimModelId = "";
    private volatile int windowsAnalysed;

    private volatile boolean recording;
    private volatile String recordingLabel;
    private final List<double[]> recorded = new ArrayList<>();
    /** Сырое окно под каждой записанной строкой: тики, из которых посчитаны
     *  колонки, сплющенные подряд. Пустой список - запись без тиков, так
     *  ведёт себя всё, что писалось до их появления. */
    private final List<double[]> recordedTicks = new ArrayList<>();
    /** Кристалльная история: те же тики плюс постановки и удары кристаллов. */
    private final me.everyone.oculusai.detection.crystal.CrystalTimeline crystal =
            new me.everyone.oculusai.detection.crystal.CrystalTimeline();
    private final List<String> recordedNames = new ArrayList<>();

    private volatile boolean attackedThisTick;
    private volatile double aimErrorThisTick = Double.NaN;
    private volatile AttackMoment momentThisTick;
    /** The server just told this client where it is: the next movement packet
     *  applies the teleport, and its rotation delta is the server's, not the
     *  player's. */
    private volatile boolean teleportPending;
    /** Ticks since the last attack, saturating at 255, 255 before any attack.
     *  A raw tick channel for the trajectory models: how the hits were spaced
     *  is a signal a window summary cannot carry. */
    private volatile int ticksSinceAttack = 255;
    /** Махнул рукой, никого не ударив. Килоаура обычно машет только по цели,
     *  человек промахивается и бьёт по воздуху. */
    private volatile boolean swungEmptyThisTick;
    /** Настоящие часы предыдущего тика: между пакетами движения не ровно 50
     *  мс, и ровность этого интервала сама по себе признак. */
    private volatile long lastSampleAtMs;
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

    /** Applies a smoothness change to an already online player. */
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

    /** Called when the server sends a position or rotation that the client
     *  must accept: a teleport, a respawn, a plugin moving the player.
     *
     *  <p>The next rotation packet the client sends applies the server's
     *  position, so the delta measured across it is the teleport's, not the
     *  player's. Leaving it in the window would teach the models that an
     *  ender pearl throws a 180-degree flick, and every window that crossed
     *  a teleport would read as one. The shard-2 contract handles exactly
     *  this: delta zero on the teleport tick, acceleration zero on it and
     *  the tick after. */
    public void noteTeleport() {
        teleportPending = true;
    }

    public void noteTeleportIfMoved(float yaw, float pitch) {
        if (Math.abs(yaw - lastYaw) > 0.001F || Math.abs(pitch - lastPitch) > 0.001F) {
            teleportPending = true;
        }
    }

    /** Marks the next sample as teleport-affected and clears the pending flag. */
    private boolean consumeTeleport() {
        if (!teleportPending) {
            return false;
        }
        teleportPending = false;
        return true;
    }

    public void addSample(float yaw, float pitch, int windowSize) {
        addSample(yaw, pitch, windowSize, AimGeometry.TickAim.NONE, true, false);
    }

    /** Один тик в окно, вместе со всем, что в нём было видно.
     *
     *  <p>Телепорт и счётчик тиков с прошлого удара проставляются здесь, и до
     *  этого не проставлялись нигде: {@code consumeTeleport} не вызывался, а
     *  {@code ticksSinceAttack} не увеличивался, так что оба канала уходили в
     *  запись константами - ноль и 255. Модель от такого канала не падает,
     *  она просто учится без него, и заметить это по метрикам нельзя. */
    public void addSample(float yaw, float pitch, int windowSize,
                          AimGeometry.TickAim aim, boolean onGround, boolean sprintingNow) {
        lastYaw = yaw;
        lastPitch = pitch;

        boolean attacked = attackedThisTick;
        // Ноль в тике удара, иначе на единицу больше прошлого, с упором в
        // 255 - тот же контракт, что читает сервис.
        ticksSinceAttack = attacked ? 0
                : (ticksSinceAttack >= 255 ? 255 : ticksSinceAttack + 1);

        long now = System.currentTimeMillis();
        long since = lastSampleAtMs == 0L ? 50L : now - lastSampleAtMs;
        lastSampleAtMs = now;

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
            while (window.size() > windowSize) {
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
            if (window.size() < windowSize) {
                return null;
            }
            return List.copyOf(window);
        }
    }

    public void clearWindow() {
        synchronized (window) {
            window.clear();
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

    /** Пустой свинг: пакет анимации руки, за которым не пришла атака.
     *
     *  <p>Ставится флагом, а не пишется сразу: тик закрывается следующим
     *  пакетом движения, и до него неизвестно, прилетит ли за этим свингом
     *  удар. Сбрасывается тем же тиком, что его прочитал. */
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
        return System.currentTimeMillis() - lastAttackMs <= combatMs;
    }

    /** Whether windows are actually arriving for this player right now.
     *
     * <p>False covers every reason a reading can stop, and they are all worth
     * showing rather than hiding behind a stale number: the player is out of
     * combat, is not swinging, their rotation is below the gate, their world is
     * excluded, they hold the bypass permission, or the service is not
     * answering. A probability left on screen from twenty seconds ago looks
     * exactly like a live one and is the thing most likely to mislead whoever
     * is watching.
     *
     * <p>A window arrives about every half second while a fight is going, so a
     * few seconds of silence is already a stop rather than a gap. */
    public boolean analysing(long staleMs) {
        return windowsAnalysed > 0
                && System.currentTimeMillis() - lastProbabilityMs <= staleMs;
    }

    /** True when the last reading is old enough that the buffer behind it is
     *  no longer evidence about what the player is doing now. */
    public boolean idle(long staleMs) {
        return lastProbabilityMs > 0L
                && System.currentTimeMillis() - lastProbabilityMs > staleMs;
    }

    /** The reading the buffer should integrate: see {@link MedianWindow}. */
    public double smooth(double value) {
        return probabilitySmoothing.add(value);
    }

    public void applyProbability(double value, double suspicion, double gain, double decay,
                                 double leak, double max, double maxStep) {
        buffer = SuspicionBuffer.add(buffer, value, suspicion, gain, decay, leak, max, maxStep);

        synchronized (bufferHistory) {
            bufferHistory.addLast(buffer);
            while (bufferHistory.size() > MAX_HISTORY) {
                bufferHistory.pollFirst();
            }
        }
        observeAimProbability(value);
    }

    public void observeAimProbability(double value) {
        long now = System.currentTimeMillis();
        probability = value;
        lastProbabilityMs = now;
        windowsAnalysed++;
        synchronized (readings) {
            readings.addLast(new Reading(now, value, buffer));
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

    /** The newest reading without copying the whole window. History uses this
     *  on every prediction; copying two hundred readings to read one was pure
     *  allocation on the server thread. */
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
    /** Bumped every time the capture is thrown away or committed.
     *
     *  <p>A window is written down the moment it is measured, and the model's
     *  answer for it arrives a round trip later. The answer is filled in by
     *  index, and between those two moments the capture may have been
     *  committed and cleared - so the index alone is not enough to say which
     *  row it belongs to. A score carrying the wrong epoch is dropped rather
     *  than written into whatever row now sits at that index. */
    private volatile int recordedEpoch;

    /** Writes one measured window down.
     *
     *  @return the row's index, for {@link #scoreRecorded} to fill in once the
     *          model has answered for it */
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

    /** Сырые окна записи, по одному на строку. */
    public List<double[]> recordedTicks() {
        synchronized (recorded) {
            return new ArrayList<>(recordedTicks);
        }
    }

    /** The epoch a row index is only valid within. */
    public int recordedEpoch() {
        return recordedEpoch;
    }

    /** Attaches the model's answer to a window that was already written down.
     *
     *  <p>What the dataset carries in its score and buffer columns: what the
     *  model said about this exact window at the time it was captured. The
     *  columns have been in the upload format from the start and have been
     *  going out empty, because analysis used to stop while recording.
     *
     *  <p>Silently does nothing for a stale epoch or an index that is no
     *  longer there. Both mean the capture was committed or dropped while the
     *  answer was in flight, which is ordinary, not an error. */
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
            // Any score still in flight belongs to rows that no longer exist.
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
        // Vanilla Java's angular step is 8 * 0.15 * (0.6 * slider + 0.2)^3.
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

    /** The probability a live display should print: the raw model answer in
     *  raw mode, the smoothed one otherwise. */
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
        aimModelId = "";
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
