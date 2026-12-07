package me.everyone.oculusai.detection.hits;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.detection.AimGeometry;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

public final class HitsTracker implements Service {

    private static final int MIN_HITS = 8;
    private static final int WINDOW_HITS = 16;
    private static final int STRIDE_HITS = 4;
    private static final long HIT_EXPIRE_MS = 25_000L;
    private static final double ALERT_THRESHOLD = 0.85D;
    private static final long ALERT_COOLDOWN_MS = 8_000L;

    private record HitEvent(
            long atMs,
            double entryClickMs,
            double aimError,
            double preErrDrop,
            double intervalMs,
            double cooldown,
            boolean crit,
            double fallDistance,
            double targetSpeed,
            int emptySwingsSincePrev,
            int sprintDropTicks
    ) {
    }

    private static final class State {
        final Deque<HitEvent> hits = new ArrayDeque<>();
        int lastTargetId = -1;
        boolean inHitbox;
        long hitboxEnteredMs;
        double errPrev1 = Double.NaN;
        double errPrev2 = Double.NaN;
        double lastTargetSpeed;
        long lastHitMs;
        int emptySwingsPending;
        int hitsSinceEmit;
        long lastAlertMs;
    }

    private static volatile HitsTracker active;

    private final OculusAI plugin;
    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    public HitsTracker(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        active = this;
    }

    @Override
    public void disable() {
        if (active == this) {
            active = null;
        }
        states.clear();
    }

    public static void dispatchTick(UUID uuid, AimGeometry.TickAim aim, boolean swungEmpty) {
        HitsTracker tracker = active;
        if (tracker != null) {
            tracker.onTick(uuid, aim, swungEmpty);
        }
    }

    public static void dispatchAttack(PlayerData data, double aimError, float fallDistance,
                                      boolean onGround, boolean sprinting) {
        HitsTracker tracker = active;
        if (tracker != null) {
            tracker.onAttack(data, aimError, fallDistance, onGround, sprinting);
        }
    }

    public void forget(UUID uuid) {
        if (uuid != null) {
            states.remove(uuid);
        }
    }

    public void onTick(UUID uuid, AimGeometry.TickAim aim, boolean swungEmpty) {
        if (uuid == null || aim == null) {
            return;
        }
        State s = states.computeIfAbsent(uuid, ignored -> new State());
        synchronized (s) {
            long now = System.currentTimeMillis();
            if (swungEmpty) {
                s.emptySwingsPending = Math.min(20, s.emptySwingsPending + 1);
            }
            if (aim.targetId() != s.lastTargetId) {
                s.lastTargetId = aim.targetId();
                s.inHitbox = false;
                s.hitboxEnteredMs = 0L;
            }
            boolean inside = aim.targetId() >= 0
                    && Double.isFinite(aim.edgeAngle())
                    && aim.edgeAngle() <= 1.2D
                    && Double.isFinite(aim.distance())
                    && aim.distance() <= 4.5D;
            if (inside && !s.inHitbox) {
                s.inHitbox = true;
                s.hitboxEnteredMs = now;
            } else if (!inside) {
                s.inHitbox = false;
                s.hitboxEnteredMs = 0L;
            }
            if (Double.isFinite(aim.centreAngle())) {
                s.errPrev2 = s.errPrev1;
                s.errPrev1 = aim.centreAngle();
            }
            if (Double.isFinite(aim.speed())) {
                s.lastTargetSpeed = aim.speed();
            }
        }
    }

    public void onAttack(PlayerData data, double aimError, float fallDistance, boolean onGround, boolean sprinting) {
        if (data == null || data.uuid() == null) {
            return;
        }
        Player player = data.player();
        if (player == null || !player.isOnline()) {
            return;
        }
        float cooldown = 1.0F;
        try {
            cooldown = player.getAttackCooldown();
        } catch (Throwable ignored) {
        }
        int sprintDrop = data.sprintDroppedTicks();
        long now = System.currentTimeMillis();
        State s = states.computeIfAbsent(data.uuid(), ignored -> new State());
        double[] featureRow = null;
        synchronized (s) {
            while (!s.hits.isEmpty() && now - s.hits.peekFirst().atMs() > HIT_EXPIRE_MS) {
                s.hits.pollFirst();
            }
            double entryClickMs;
            if (s.inHitbox && s.hitboxEnteredMs > 0L) {
                entryClickMs = Math.max(0.0D, Math.min(600.0D, (double) (now - s.hitboxEnteredMs)));
            } else {
                entryClickMs = 260.0D;
            }
            double cleanErr = Double.isFinite(aimError) ? Math.max(0.0D, Math.min(90.0D, aimError)) : 0.0D;
            double preDrop = Double.isFinite(s.errPrev2) ? (s.errPrev2 - cleanErr) : 0.0D;
            double intervalMs = s.lastHitMs > 0L
                    ? Math.max(20.0D, Math.min(2000.0D, (double) (now - s.lastHitMs)))
                    : 500.0D;
            s.lastHitMs = now;
            int misses = s.emptySwingsPending;
            s.emptySwingsPending = 0;
            boolean crit = !onGround && fallDistance > 0.0F;
            s.hits.addLast(new HitEvent(
                    now,
                    entryClickMs,
                    cleanErr,
                    preDrop,
                    intervalMs,
                    Math.max(0.0D, Math.min(1.0D, cooldown)),
                    crit,
                    Math.max(0.0D, fallDistance),
                    Math.max(0.0D, s.lastTargetSpeed),
                    misses,
                    sprintDrop
            ));
            while (s.hits.size() > WINDOW_HITS) {
                s.hits.pollFirst();
            }
            s.hitsSinceEmit++;
            if (s.hits.size() >= MIN_HITS && s.hitsSinceEmit >= STRIDE_HITS) {
                s.hitsSinceEmit = 0;
                featureRow = extractFeatures(s.hits);
            }
        }
        if (featureRow == null) {
            return;
        }
        if (plugin.hitsData() != null) {
            plugin.hitsData().recordWindow(data.uuid(), featureRow);
        }
        if (!plugin.config().analysisEnabled() || !plugin.api().hitsModel()) {
            return;
        }
        if (!plugin.getConfig().getBoolean("checks.hits.enabled", true)) {
            return;
        }
        final double[] row = featureRow;
        plugin.api().predictHits(data.uuid(), HitsSchema.toMap(row)).thenAccept(prob -> {
            if (prob == null || !Double.isFinite(prob)) {
                return;
            }
            data.hitsProbability(prob);
            if (prob >= ALERT_THRESHOLD) {
                long alertNow = System.currentTimeMillis();
                boolean shouldAlert;
                synchronized (s) {
                    shouldAlert = alertNow - s.lastAlertMs >= ALERT_COOLDOWN_MS;
                    if (shouldAlert) {
                        s.lastAlertMs = alertNow;
                    }
                }
                if (shouldAlert) {
                    plugin.mainThread().run(() -> {
                        if (data.player() == null || !data.player().isOnline()) {
                            return;
                        }
                        if (plugin.sentinel() != null) {
                            plugin.sentinel().recordFlag(data.uuid(), "hits", "combat", 1, prob * 10.0D);
                        }
                        String detail = String.format(Locale.ROOT,
                                "<accent>%s <gray>flagged <white>Trigger <dark_gray>(<accent>%.0f%%<dark_gray>, <gray>entry=%.0fms miss=%.0f%%<dark_gray>)",
                                data.name(), prob * 100.0D, row[0], row[20] * 100.0D);
                        plugin.alerts().announce(detail);
                    });
                }
            }
        });
    }

    private static double[] extractFeatures(Deque<HitEvent> window) {
        int n = window.size();
        double[] entry = new double[n];
        double[] err = new double[n];
        double[] preDrop = new double[n];
        double[] interval = new double[n];
        double[] cd = new double[n];
        double[] critFalls = new double[n];
        double[] speed = new double[n];
        double[] sprintDrops = new double[n];

        int fastEntry = 0;
        int zeroTickEntry = 0;
        int fullCharge = 0;
        int crits = 0;
        int moving = 0;
        int totalMisses = 0;
        int sprintResets = 0;

        int i = 0;
        for (HitEvent e : window) {
            entry[i] = e.entryClickMs();
            if (e.entryClickMs() <= 60.0D) fastEntry++;
            if (e.entryClickMs() <= 15.0D) zeroTickEntry++;
            err[i] = e.aimError();
            preDrop[i] = e.preErrDrop();
            interval[i] = e.intervalMs();
            cd[i] = e.cooldown();
            if (e.cooldown() >= 0.92D) fullCharge++;
            if (e.crit()) {
                critFalls[crits++] = e.fallDistance();
            }
            speed[i] = e.targetSpeed();
            if (e.targetSpeed() > 0.08D) moving++;
            totalMisses += e.emptySwingsSincePrev();
            if (e.sprintDropTicks() >= 0 && e.sprintDropTicks() <= 4) {
                sprintDrops[sprintResets++] = e.sprintDropTicks();
            }
            i++;
        }

        double[] sortedEntry = Arrays.copyOf(entry, n);
        Arrays.sort(sortedEntry);
        double entryMin = sortedEntry[0];
        double entryP25 = sortedEntry[Math.max(0, (n - 1) / 4)];
        double entryP75 = sortedEntry[Math.min(n - 1, (3 * (n - 1)) / 4)];
        double entryIqr = Math.max(0.0D, entryP75 - entryP25);

        double intMean = mean(interval, n);
        double intStd = std(interval, n, intMean);
        double intCv = intStd / Math.max(intMean, 1.0D);

        double cdMean = mean(cd, n);
        double cdStd = std(cd, n, cdMean);
        double critFallStd = crits >= 2 ? std(critFalls, crits, mean(critFalls, crits)) : 0.0D;
        double sprintResetStd = sprintResets >= 2
                ? std(sprintDrops, sprintResets, mean(sprintDrops, sprintResets))
                : 0.0D;
        double missRatio = (double) totalMisses / Math.max(1, n + totalMisses);

        double entryMean = mean(entry, n);
        double errMean = mean(err, n);

        return new double[]{
                entryMean,
                std(entry, n, entryMean),
                entryMin,
                entryP25,
                (double) fastEntry / n,
                (double) zeroTickEntry / n,
                errMean,
                std(err, n, errMean),
                mean(preDrop, n),
                intMean,
                intStd,
                intCv,
                cdMean,
                cdStd,
                (double) fullCharge / n,
                (double) crits / n,
                critFallStd,
                mean(speed, n),
                (double) moving / n,
                (double) n,
                missRatio,
                entryIqr,
                (double) sprintResets / n,
                sprintResetStd
        };
    }

    private static double mean(double[] arr, int len) {
        if (len <= 0) return 0.0D;
        double sum = 0.0D;
        for (int i = 0; i < len; i++) sum += arr[i];
        return sum / len;
    }

    private static double std(double[] arr, int len, double m) {
        if (len <= 1) return 0.0D;
        double sum = 0.0D;
        for (int i = 0; i < len; i++) {
            double d = arr[i] - m;
            sum += d * d;
        }
        return Math.sqrt(sum / len);
    }
}
