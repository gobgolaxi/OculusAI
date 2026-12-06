package me.everyone.oculusai.detection.sentinel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.util.player.PlayerData;

/**
 * Rolling 30s / 120s alert-fusion tracker for Oculus Sentinel (schema v9).
 * Aggregates check flags across all categories, cross-category timing, Aim/Crystal scores,
 * and network ping/jitter into a 24-feature vector.
 */
public final class SentinelTracker {

    private static final long SHORT_MS = 30_000L;
    private static final long LONG_MS = 120_000L;
    private static final int MAX_EVENTS = 256;
    private static final int MAX_PINGS = 24;

    private record FlagEvent(long atMs, CheckCategory category, double severity) {
    }

    private final Deque<FlagEvent> events = new ArrayDeque<>();
    private final Deque<Integer> pings = new ArrayDeque<>();
    private final List<double[]> recorded = new ArrayList<>();

    private volatile boolean recording;
    private volatile double probability = Double.NaN;
    private volatile int windowsEvaluated;
    private volatile long lastVerdictMs;

    public synchronized void recordFlag(CheckCategory category, double severity) {
        long now = System.currentTimeMillis();
        events.addLast(new FlagEvent(now, category, Math.max(0.0D, severity)));
        while (events.size() > MAX_EVENTS) {
            events.removeFirst();
        }
        prune(now);
    }

    public synchronized void samplePing(int pingMs) {
        if (pingMs < 0) {
            return;
        }
        pings.addLast(pingMs);
        while (pings.size() > MAX_PINGS) {
            pings.removeFirst();
        }
    }

    public synchronized void recording(boolean active) {
        this.recording = active;
    }

    public boolean recording() {
        return recording;
    }

    public synchronized int recordedCount() {
        return recorded.size();
    }

    public synchronized List<double[]> drainRecorded() {
        List<double[]> out = new ArrayList<>(recorded);
        recorded.clear();
        return out;
    }

    public synchronized double[] captureWindow(PlayerData data, boolean storeIfRecording) {
        long now = System.currentTimeMillis();
        prune(now);

        int sim30 = 0, sim120 = 0;
        double simMaxOff = 0.0D;
        int combat30 = 0, combat120 = 0;
        int bad30 = 0, bad120 = 0;
        int order30 = 0, order120 = 0;
        int player30 = 0, player120 = 0;

        int catMask30 = 0;
        int catMask120 = 0;
        long minCrossMs = 30_000L;
        FlagEvent prev = null;

        for (FlagEvent ev : events) {
            boolean in30 = (now - ev.atMs()) <= SHORT_MS;
            int bit = 1 << ev.category().ordinal();
            catMask120 |= bit;
            if (in30) {
                catMask30 |= bit;
            }
            switch (ev.category()) {
                case SIMULATION -> {
                    sim120++;
                    if (in30) sim30++;
                    if (ev.severity() > simMaxOff) simMaxOff = ev.severity();
                }
                case COMBAT -> {
                    combat120++;
                    if (in30) combat30++;
                }
                case BAD_PACKETS -> {
                    bad120++;
                    if (in30) bad30++;
                }
                case PACKET_ORDER -> {
                    order120++;
                    if (in30) order30++;
                }
                case PLAYER -> {
                    player120++;
                    if (in30) player30++;
                }
            }
            if (prev != null && prev.category() != ev.category()) {
                long dt = Math.max(0L, ev.atMs() - prev.atMs());
                if (dt < minCrossMs) {
                    minCrossMs = dt;
                }
            }
            prev = ev;
        }

        int total30 = sim30 + combat30 + bad30 + order30 + player30;
        int total120 = sim120 + combat120 + bad120 + order120 + player120;
        int distinct30 = Integer.bitCount(catMask30);
        int distinct120 = Integer.bitCount(catMask120);
        double vlRatePerMin = total120 * 0.5D;

        double aimCur = data.windowsAnalysed() > 0 ? safe(data.displayProbability(false)) : 0.0D;
        double aimMax = data.topProbabilities().stream().mapToDouble(Double::doubleValue).max().orElse(aimCur);
        double aimBuf = safe(data.buffer());
        double cryCur = safe(data.crystal().probability());
        double cryBuf = safe(data.crystal().buffer());

        double pingMean = 0.0D;
        double pingJitter = 0.0D;
        if (!pings.isEmpty()) {
            double sum = 0.0D;
            for (int p : pings) {
                sum += p;
            }
            pingMean = sum / pings.size();
            double var = 0.0D;
            for (int p : pings) {
                double d = p - pingMean;
                var += d * d;
            }
            pingJitter = Math.sqrt(var / pings.size());
        }

        double[] row = new double[]{
                sim30, sim120, simMaxOff,
                combat30, combat120,
                bad30, bad120,
                order30, order120,
                player30, player120,
                total30, total120,
                distinct30, distinct120,
                minCrossMs, vlRatePerMin,
                aimCur, aimMax, aimBuf,
                cryCur, cryBuf,
                pingMean, pingJitter
        };

        if (storeIfRecording && recording) {
            recorded.add(row);
        }
        return row;
    }

    public static Map<String, Double> toFeatureMap(double[] row) {
        Map<String, Double> map = new LinkedHashMap<>(SentinelSchema.COLUMNS.size());
        for (int i = 0; i < SentinelSchema.COLUMNS.size() && i < row.length; i++) {
            map.put(SentinelSchema.COLUMNS.get(i), row[i]);
        }
        return map;
    }

    public synchronized void recordVerdict(double prob) {
        if (Double.isNaN(prob)) {
            return;
        }
        if (Double.isNaN(this.probability)) {
            this.probability = prob;
        } else {
            // Smooth EMA across 5s windows
            this.probability = 0.45D * prob + 0.55D * this.probability;
        }
        this.windowsEvaluated++;
        this.lastVerdictMs = System.currentTimeMillis();
    }

    public double probability() {
        return probability;
    }

    public int windowsEvaluated() {
        return windowsEvaluated;
    }

    public boolean hasEnoughData() {
        return windowsEvaluated >= SentinelSchema.MIN_VERDICT_WINDOWS && !Double.isNaN(probability);
    }

    public long lastVerdictMs() {
        return lastVerdictMs;
    }

    private void prune(long now) {
        while (!events.isEmpty() && (now - events.peekFirst().atMs()) > LONG_MS) {
            events.removeFirst();
        }
    }

    private static double safe(double v) {
        return Double.isFinite(v) ? v : 0.0D;
    }
}
