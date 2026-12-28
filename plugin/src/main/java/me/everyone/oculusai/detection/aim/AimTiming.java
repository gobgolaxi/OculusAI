package me.everyone.oculusai.detection.aim;

import me.everyone.oculusai.detection.sample.RotationSample;
import me.everyone.oculusai.detection.sample.RotationWindowCodec;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.function.IntToLongFunction;

/** Arrival timing, not a ping estimate or a judgement about the player. */
public record AimTiming(long maxGapMs, int stalls, int catchups, boolean nearAttack, boolean severe) {
    static final long STALE_MS = 400L;
    private static final long STALL_MS = 240L;
    private static final long CATCHUP_MS = 140L;
    private static final long BUNCHED_MS = 10L;

    static boolean unstable(List<RotationSample> window) {
        return inspect(window).disturbed();
    }

    static AimTiming inspect(List<RotationSample> window) {
        return inspect(window.size(), i -> window.get(i).sinceLastMs(), i -> window.get(i).attacked());
    }

    /** The same classification for local files and restored uploads, including older captures. */
    public static AimTiming fromTicks(double[] flat) {
        int stride = RotationWindowCodec.CHANNELS.size();
        int elapsed = RotationWindowCodec.CHANNELS.indexOf("since_last_ms");
        int attack = RotationWindowCodec.CHANNELS.indexOf("attacked");
        if (flat.length < stride * 2 || flat.length % stride != 0) {
            return null;
        }
        return inspect(flat.length / stride, i -> (long) flat[i * stride + elapsed],
                i -> flat[i * stride + attack] > 0.5D);
    }

    private static AimTiming inspect(int size, IntToLongFunction gapAt, IntPredicate attackAt) {
        long maxGap = 0L;
        int stalls = 0;
        int catchups = 0;
        boolean nearAttack = false;
        boolean severe = false;
        // The first interval began outside this window; don't carry a hitch into a fresh fight.
        for (int i = 1; i < size; i++) {
            long gap = gapAt.applyAsLong(i);
            maxGap = Math.max(maxGap, gap);
            if (gap < CATCHUP_MS) {
                continue;
            }
            boolean catchup = (i + 1 < size && gapAt.applyAsLong(i + 1) <= BUNCHED_MS)
                    || (i + 2 < size && gapAt.applyAsLong(i + 2) <= BUNCHED_MS);
            if (!catchup && gap < STALL_MS) {
                continue;
            }
            if (gap >= STALL_MS) {
                stalls++;
            }
            if (catchup) {
                catchups++;
            }
            // Only the original severe timing failures should restart the model warmup.
            severe |= gap >= 350L || (gap >= 200L && catchup);
            for (int k = Math.max(0, i - 2); k <= i + 2 && k < size; k++) {
                nearAttack |= attackAt.test(k);
            }
        }
        return new AimTiming(maxGap, stalls, catchups, nearAttack, severe);
    }

    boolean disturbed() {
        return stalls > 0 || catchups > 0;
    }

    public boolean diagnosticOnly() {
        return severe || nearAttack;
    }
}
