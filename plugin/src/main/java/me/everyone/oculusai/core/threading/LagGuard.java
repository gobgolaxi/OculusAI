package me.everyone.oculusai.core.threading;

import java.util.concurrent.atomic.AtomicLong;

/** Detects server main-thread MSPT spikes so client rotation windows aren't penalized during server freezes. */
public final class LagGuard {

    private static final long SPIKE_THRESHOLD_NANOS = 120_000_000L; // 120 ms tick delta
    private static final long COOLDOWN_NANOS = 1_500_000_000L;      // 1.5 s grace window

    private volatile long lastTickNanos = System.nanoTime();
    private volatile long unstableUntilNanos;
    private volatile long lastSpikeAtMs;
    private volatile long lastSpikeDurationMs;
    private final AtomicLong totalSpikes = new AtomicLong();

    public void onTick() {
        long now = System.nanoTime();
        long delta = now - lastTickNanos;
        lastTickNanos = now;
        if (delta > SPIKE_THRESHOLD_NANOS) {
            unstableUntilNanos = now + COOLDOWN_NANOS;
            lastSpikeAtMs = System.currentTimeMillis();
            lastSpikeDurationMs = delta / 1_000_000L;
            totalSpikes.incrementAndGet();
        }
    }

    public boolean serverLagging() {
        return System.nanoTime() < unstableUntilNanos;
    }

    public long totalSpikes() {
        return totalSpikes.get();
    }

    public long lastSpikeAtMs() {
        return lastSpikeAtMs;
    }

    public long lastSpikeDurationMs() {
        return lastSpikeDurationMs;
    }
}
