package me.everyone.oculusai.detection.sentinel;

import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.network.UploadQueue;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class SentinelTracker implements Service {

    private static final long WINDOW_60S_MS = 60_000L;
    private static final long WINDOW_5M_MS = 300_000L;
    private static final long COOCCURRENCE_MS = 5_000L;
    private static final long PREDICT_COOLDOWN_MS = 3_500L;
    private static final long PERIODIC_PREDICT_MS = 6_000L;
    private static final long RECORD_INTERVAL_MS = 2_000L;
    private static final double EMA_ALPHA = 0.35D;
    private static final int MAX_FLAGS_STORED = 512;
    private static final int MAX_PROB_SAMPLES = 256;
    private static final int MAX_NET_SAMPLES = 128;

    private record FlagEvent(long atMs, String checkId, String category, int vl, double buffer) {}

    private record ProbSample(long atMs, double prob) {}

    private record NetSample(long atMs, int pingMs, double tps) {}

    public record RecordingInfo(UUID uuid, String player, String label, int samples, long startedAtMs) {}

    private static final class RecordingSession {
        final UUID uuid;
        final String player;
        final String label;
        final long startedAtMs;
        final List<double[]> rows = new ArrayList<>();
        long lastCaptureMs;

        RecordingSession(UUID uuid, String player, String label, long startedAtMs) {
            this.uuid = uuid;
            this.player = player;
            this.label = label;
            this.startedAtMs = startedAtMs;
        }
    }

    private static final class PlayerSentinelState {
        final Deque<FlagEvent> flags = new ArrayDeque<>();
        final Deque<ProbSample> aimProbs = new ArrayDeque<>();
        final Deque<ProbSample> crystalProbs = new ArrayDeque<>();
        final Deque<NetSample> netSamples = new ArrayDeque<>();
        double aimEma = Double.NaN;
        double crystalEma = Double.NaN;
        long lastPredictMs;
        boolean dirty;
    }

    private final OculusAI plugin;
    private final Map<UUID, PlayerSentinelState> states = new ConcurrentHashMap<>();
    private final Map<UUID, Object> inFlight = new ConcurrentHashMap<>();
    private final Map<UUID, RecordingSession> recordings = new ConcurrentHashMap<>();
    private TickLoop.Handle tickTask;
    private Method tpsMethod;
    private boolean tpsChecked;

    public SentinelTracker(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        tickTask = plugin.ticks().every(20L, this::tickSecond);
    }

    @Override
    public void disable() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        for (UUID uuid : new ArrayList<>(recordings.keySet())) {
            stopRecording(uuid);
        }
        states.clear();
        inFlight.clear();
        recordings.clear();
    }

    public void recordFlag(UUID uuid, String checkId, String category, int vl, double buffer) {
        if (uuid == null || checkId == null) {
            return;
        }
        long now = System.currentTimeMillis();
        PlayerSentinelState state = states.computeIfAbsent(uuid, ignored -> new PlayerSentinelState());
        synchronized (state) {
            state.flags.addLast(new FlagEvent(
                    now,
                    checkId.toLowerCase(Locale.ROOT),
                    category == null ? "" : category.toLowerCase(Locale.ROOT),
                    vl,
                    Double.isFinite(buffer) ? buffer : 0.0D
            ));
            while (state.flags.size() > MAX_FLAGS_STORED) {
                state.flags.pollFirst();
            }
            pruneFlagsLocked(state, now);
            state.dirty = true;
        }
        plugin.worker().execute(() -> maybeScore(uuid, now, true));
    }

    public void recordAimProb(UUID uuid, double prob) {
        if (uuid == null || !Double.isFinite(prob)) {
            return;
        }
        long now = System.currentTimeMillis();
        double clamped = Math.max(0.0D, Math.min(1.0D, prob));
        PlayerSentinelState state = states.computeIfAbsent(uuid, ignored -> new PlayerSentinelState());
        synchronized (state) {
            state.aimProbs.addLast(new ProbSample(now, clamped));
            while (state.aimProbs.size() > MAX_PROB_SAMPLES) {
                state.aimProbs.pollFirst();
            }
            state.aimEma = Double.isNaN(state.aimEma)
                    ? clamped
                    : EMA_ALPHA * clamped + (1.0D - EMA_ALPHA) * state.aimEma;
            pruneProbsLocked(state.aimProbs, now);
            state.dirty = true;
        }
    }

    public void recordCrystalProb(UUID uuid, double prob) {
        if (uuid == null || !Double.isFinite(prob)) {
            return;
        }
        long now = System.currentTimeMillis();
        double clamped = Math.max(0.0D, Math.min(1.0D, prob));
        PlayerSentinelState state = states.computeIfAbsent(uuid, ignored -> new PlayerSentinelState());
        synchronized (state) {
            state.crystalProbs.addLast(new ProbSample(now, clamped));
            while (state.crystalProbs.size() > MAX_PROB_SAMPLES) {
                state.crystalProbs.pollFirst();
            }
            state.crystalEma = Double.isNaN(state.crystalEma)
                    ? clamped
                    : EMA_ALPHA * clamped + (1.0D - EMA_ALPHA) * state.crystalEma;
            pruneProbsLocked(state.crystalProbs, now);
            state.dirty = true;
        }
    }

    public void recordNetwork(UUID uuid, int pingMs, double tps) {
        if (uuid == null) {
            return;
        }
        long now = System.currentTimeMillis();
        int safePing = Math.max(0, Math.min(5000, pingMs));
        double safeTps = Double.isFinite(tps) ? Math.max(0.0D, Math.min(20.0D, tps)) : 20.0D;
        PlayerSentinelState state = states.computeIfAbsent(uuid, ignored -> new PlayerSentinelState());
        synchronized (state) {
            state.netSamples.addLast(new NetSample(now, safePing, safeTps));
            while (state.netSamples.size() > MAX_NET_SAMPLES) {
                state.netSamples.pollFirst();
            }
            pruneNetLocked(state.netSamples, now);
        }
    }

    public double[] snapshot(UUID uuid) {
        double[] out = new double[SentinelSchema.COLUMNS.size()];
        if (uuid == null) {
            out[24] = 20.0D;
            return out;
        }
        long now = System.currentTimeMillis();
        long cutoff60 = now - WINDOW_60S_MS;
        PlayerData data = plugin.data().get(uuid);
        double sessionAgeS = data == null ? 0.0D : Math.max(0.0D, (now - data.sessionStartedAt()) / 1000.0D);

        PlayerSentinelState state = states.get(uuid);
        if (state == null) {
            out[24] = currentTps();
            out[25] = sessionAgeS;
            return out;
        }

        int simVl = 0;
        double simMaxBuf = 0.0D;
        int reachVl = 0;
        int angleVl = 0;
        int wallVl = 0;
        int hitboxVl = 0;
        int critVl = 0;
        int badPacketsVl = 0;
        int packetOrderVl = 0;
        int packetLagVl = 0;
        int invMoveVl = 0;
        int invSwapVl = 0;
        int itemDelayVl = 0;
        int autoTotemVl = 0;

        Set<String> distinctChecks = new HashSet<>();
        int cooccurrencePairs = 0;

        double aimMean = 0.0D;
        double aimMax = 0.0D;
        double aimEma = 0.0D;
        double crystalMean = 0.0D;
        double crystalMax = 0.0D;
        double crystalEma = 0.0D;
        double pingMean = 0.0D;
        double pingJitter = 0.0D;
        double tpsMin = 20.0D;

        synchronized (state) {
            pruneFlagsLocked(state, now);
            pruneProbsLocked(state.aimProbs, now);
            pruneProbsLocked(state.crystalProbs, now);
            pruneNetLocked(state.netSamples, now);

            List<FlagEvent> recent60 = new ArrayList<>();
            for (FlagEvent ev : state.flags) {
                if (ev.atMs() < cutoff60) {
                    continue;
                }
                recent60.add(ev);
                distinctChecks.add(ev.checkId());
                String id = ev.checkId();
                if (id.startsWith("simulation")) {
                    simVl++;
                    if (ev.buffer() > simMaxBuf) {
                        simMaxBuf = ev.buffer();
                    }
                } else if (id.contains("reach")) {
                    reachVl++;
                } else if (id.contains("angle")) {
                    angleVl++;
                } else if (id.contains("wall")) {
                    wallVl++;
                } else if (id.contains("hitbox")) {
                    hitboxVl++;
                } else if (id.contains("crit")) {
                    critVl++;
                } else if (id.startsWith("badpackets") || "badpackets".equals(ev.category())) {
                    badPacketsVl++;
                } else if (id.contains("lag")) {
                    packetLagVl++;
                } else if (id.startsWith("packetorder") || "packetorder".equals(ev.category())) {
                    packetOrderVl++;
                } else if (id.contains("inventorymove") || id.contains("invmove")) {
                    invMoveVl++;
                } else if (id.contains("inventoryswap") || id.contains("invswap")) {
                    invSwapVl++;
                } else if (id.contains("itemdelay")) {
                    itemDelayVl++;
                } else if (id.contains("autototem")) {
                    autoTotemVl++;
                }
            }

            // Count distinct-category co-occurrences within 5s window
            Map<String, Long> lastCategoryAt = new HashMap<>();
            for (FlagEvent ev : recent60) {
                String cat = ev.category().isEmpty() ? ev.checkId() : ev.category();
                for (Map.Entry<String, Long> prev : lastCategoryAt.entrySet()) {
                    if (!prev.getKey().equals(cat) && (ev.atMs() - prev.getValue()) <= COOCCURRENCE_MS) {
                        cooccurrencePairs++;
                    }
                }
                lastCategoryAt.put(cat, ev.atMs());
            }

            if (!state.aimProbs.isEmpty()) {
                double sum = 0.0D;
                for (ProbSample s : state.aimProbs) {
                    sum += s.prob();
                    if (s.prob() > aimMax) {
                        aimMax = s.prob();
                    }
                }
                aimMean = sum / state.aimProbs.size();
            }
            aimEma = Double.isNaN(state.aimEma) ? 0.0D : state.aimEma;

            if (!state.crystalProbs.isEmpty()) {
                double sum = 0.0D;
                for (ProbSample s : state.crystalProbs) {
                    sum += s.prob();
                    if (s.prob() > crystalMax) {
                        crystalMax = s.prob();
                    }
                }
                crystalMean = sum / state.crystalProbs.size();
            }
            crystalEma = Double.isNaN(state.crystalEma) ? 0.0D : state.crystalEma;

            if (!state.netSamples.isEmpty()) {
                double sumPing = 0.0D;
                double minTps = 20.0D;
                int prevPing = -1;
                double jitterSum = 0.0D;
                int jitterCount = 0;
                for (NetSample ns : state.netSamples) {
                    sumPing += ns.pingMs();
                    if (ns.tps() < minTps) {
                        minTps = ns.tps();
                    }
                    if (prevPing >= 0) {
                        jitterSum += Math.abs(ns.pingMs() - prevPing);
                        jitterCount++;
                    }
                    prevPing = ns.pingMs();
                }
                pingMean = sumPing / state.netSamples.size();
                pingJitter = jitterCount > 0 ? jitterSum / jitterCount : 0.0D;
                tpsMin = minTps;
            } else {
                tpsMin = currentTps();
            }
        }

        out[0] = simVl;
        out[1] = simMaxBuf;
        out[2] = reachVl;
        out[3] = angleVl;
        out[4] = wallVl;
        out[5] = hitboxVl;
        out[6] = critVl;
        out[7] = badPacketsVl;
        out[8] = packetOrderVl;
        out[9] = packetLagVl;
        out[10] = invMoveVl;
        out[11] = invSwapVl;
        out[12] = itemDelayVl;
        out[13] = autoTotemVl;
        out[14] = aimMean;
        out[15] = aimMax;
        out[16] = aimEma;
        out[17] = crystalMean;
        out[18] = crystalMax;
        out[19] = crystalEma;
        out[20] = distinctChecks.size();
        out[21] = cooccurrencePairs;
        out[22] = pingMean;
        out[23] = pingJitter;
        out[24] = tpsMin;
        out[25] = sessionAgeS;
        return out;
    }

    public Map<String, Double> snapshotMap(UUID uuid) {
        double[] values = snapshot(uuid);
        Map<String, Double> map = new LinkedHashMap<>(SentinelSchema.COLUMNS.size());
        for (int i = 0; i < SentinelSchema.COLUMNS.size(); i++) {
            map.put(SentinelSchema.COLUMNS.get(i), values[i]);
        }
        return map;
    }

    public boolean startRecording(PlayerData data, String label) {
        if (data == null) {
            return false;
        }
        String normalized = normalizeLabel(label);
        if (normalized == null) {
            return false;
        }
        long now = System.currentTimeMillis();
        recordings.put(data.uuid(), new RecordingSession(data.uuid(), data.name(), normalized, now));
        return true;
    }

    public CompletableFuture<Integer> stopRecording(UUID uuid) {
        RecordingSession session = recordings.remove(uuid);
        if (session == null) {
            return CompletableFuture.completedFuture(0);
        }
        List<double[]> rows;
        synchronized (session) {
            rows = new ArrayList<>(session.rows);
        }
        if (rows.isEmpty()) {
            rows.add(snapshot(uuid));
        }
        UploadQueue.Batch batch = new UploadQueue.Batch(
                session.label,
                session.player,
                session.uuid.toString(),
                SentinelSchema.COLUMNS,
                rows,
                true,
                "sentinel",
                session.uuid.toString(),
                List.of(),
                SentinelSchema.VERSION
        );
        return plugin.uploads().submit(batch);
    }

    public List<RecordingInfo> activeRecordings() {
        List<RecordingInfo> out = new ArrayList<>();
        for (RecordingSession session : recordings.values()) {
            int count;
            synchronized (session) {
                count = session.rows.size();
            }
            out.add(new RecordingInfo(session.uuid, session.player, session.label, count, session.startedAtMs));
        }
        return out;
    }

    public boolean isRecording(UUID uuid) {
        return uuid != null && recordings.containsKey(uuid);
    }

    public void forget(UUID uuid) {
        if (uuid == null) {
            return;
        }
        if (recordings.containsKey(uuid)) {
            stopRecording(uuid);
        }
        states.remove(uuid);
        inFlight.remove(uuid);
    }

    private record PingSample(UUID uuid, int ping) {}

    private void tickSecond() {
        long now = System.currentTimeMillis();
        double tps = currentTps();
        var online = plugin.getServer().getOnlinePlayers();
        if (online.isEmpty()) {
            return;
        }
        List<PingSample> batch = new ArrayList<>(online.size());
        for (Player player : online) {
            batch.add(new PingSample(player.getUniqueId(), safePing(player)));
        }
        plugin.worker().execute(() -> processSecondBatch(batch, now, tps));
    }

    private void processSecondBatch(List<PingSample> batch, long now, double tps) {
        for (PingSample sample : batch) {
            UUID uuid = sample.uuid();
            recordNetwork(uuid, sample.ping(), tps);

            RecordingSession rec = recordings.get(uuid);
            if (rec != null && (now - rec.lastCaptureMs) >= RECORD_INTERVAL_MS) {
                double[] row = snapshot(uuid);
                synchronized (rec) {
                    rec.rows.add(row);
                    rec.lastCaptureMs = now;
                }
            }

            maybeScore(uuid, now, false);
        }
    }

    private void maybeScore(UUID uuid, long now, boolean fromFlag) {
        if (!plugin.config().analysisEnabled()
                || !plugin.getConfig().getBoolean("checks.sentinel.enabled", true)
                || !plugin.api().reachable()
                || !plugin.api().sentinelModel()) {
            return;
        }
        PlayerData data = plugin.data().get(uuid);
        if (data == null || data.player() == null || !data.player().isOnline()) {
            return;
        }
        if (plugin.bypass().isBypassed(data.player()) || plugin.api().excluded(data.player())) {
            return;
        }
        PlayerSentinelState state = states.get(uuid);
        if (state == null) {
            return;
        }
        boolean focused = plugin.mod() != null && plugin.mod().isFocused(uuid);
        long minInterval = focused
                ? 1_500L
                : (fromFlag ? PREDICT_COOLDOWN_MS : PERIODIC_PREDICT_MS);
        Object request = new Object();
        synchronized (state) {
            if (now - state.lastPredictMs < minInterval) {
                return;
            }
            if (!fromFlag && !focused && !state.dirty && data.sentinelVerdict() != null) {
                return;
            }
            if (inFlight.putIfAbsent(uuid, request) != null) return;
            state.lastPredictMs = now;
            state.dirty = false;
        }
        try {
            Map<String, Double> features = snapshotMap(uuid);
            if (!fromFlag && !focused
                    && data.windowsAnalysed() < 10
                    && features.getOrDefault("distinct_checks_60s", 0.0D) < 1.0D
                    && features.getOrDefault("aim_prob_max", 0.0D) < 0.78D) {
                inFlight.remove(uuid, request);
                return;
            }
            plugin.api().predictSentinel(uuid, features)
                    .orTimeout(Math.max(3000L, plugin.config().apiTimeoutMs() + 1000L), TimeUnit.MILLISECONDS)
                    .thenAccept(verdict -> {
                        if (verdict == null || Double.isNaN(verdict.probability())) {
                            synchronized (state) { state.dirty = true; }
                            return;
                        }
                        plugin.platform().onEntity(data.player(), () -> {
                            if (!data.player().isOnline()) {
                                return;
                            }
                            data.sentinelVerdict(verdict);
                            plugin.checks().onSentinelPrediction(data);
                        });
                    })
                    .whenComplete((ignored, failure) -> {
                        inFlight.remove(uuid, request);
                        if (failure != null) {
                            synchronized (state) { state.dirty = true; }
                            plugin.getLogger().log(java.util.logging.Level.WARNING,
                                    "Sentinel request failed; next interval will be retried", failure);
                        }
                    });
        } catch (RuntimeException failure) {
            inFlight.remove(uuid, request);
            synchronized (state) { state.dirty = true; }
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Could not start sentinel request; next interval will be retried", failure);
        }
    }

    private static String normalizeLabel(String raw) {
        if (raw == null) {
            return null;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "legit" -> "legit";
            case "cheat", "cheater" -> "cheater";
            default -> null;
        };
    }

    private static void pruneFlagsLocked(PlayerSentinelState state, long now) {
        long cutoff = now - WINDOW_5M_MS;
        while (!state.flags.isEmpty() && state.flags.peekFirst().atMs() < cutoff) {
            state.flags.pollFirst();
        }
    }

    private static void pruneProbsLocked(Deque<ProbSample> deque, long now) {
        long cutoff = now - WINDOW_60S_MS;
        while (!deque.isEmpty() && deque.peekFirst().atMs() < cutoff) {
            deque.pollFirst();
        }
    }

    private static void pruneNetLocked(Deque<NetSample> deque, long now) {
        long cutoff = now - WINDOW_60S_MS;
        while (!deque.isEmpty() && deque.peekFirst().atMs() < cutoff) {
            deque.pollFirst();
        }
    }

    private static int safePing(Player player) {
        try {
            return player.getPing();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private double currentTps() {
        if (!tpsChecked) {
            tpsChecked = true;
            try {
                tpsMethod = Bukkit.getServer().getClass().getMethod("getTPS");
            } catch (Throwable ignored) {
                tpsMethod = null;
            }
        }
        if (tpsMethod != null) {
            try {
                Object result = tpsMethod.invoke(Bukkit.getServer());
                if (result instanceof double[] arr && arr.length > 0 && Double.isFinite(arr[0])) {
                    return Math.max(0.0D, Math.min(20.0D, arr[0]));
                }
            } catch (Throwable ignored) {
            }
        }
        return 20.0D;
    }
}
