package me.everyone.oculusai.movement;

/** Notices clients that run more ticks than real time allows. */
public final class TickClock {

    private static final long TICK = 50_000_000L;
    /** A client that froze catches up on as many as ten ticks at once; the rest is network jitter. */
    private static final long SLACK = 10L * TICK + 120_000_000L;

    private long clock = Long.MIN_VALUE;

    /** Counts one client tick and returns how many nanoseconds it is ahead of real time, negative when fine. */
    public long tick(long arrivedNanos, long provenNanos) {
        clock = Math.max(clock, (clock == Long.MIN_VALUE ? arrivedNanos : provenNanos) - SLACK) + TICK;
        long ahead = clock - arrivedNanos;
        if (ahead > 0L) {
            clock -= TICK;
        }
        return ahead;
    }

    public void reset() {
        clock = Long.MIN_VALUE;
    }
}
