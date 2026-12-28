package me.everyone.packetapi.metrics;

import java.util.concurrent.atomic.LongAdder;

/**
 * Lock-free runtime telemetry and CPU load counters for {@code OculusPacketAPI}.
 */
public final class PacketMetrics {

    private final long startedAtNanos = System.nanoTime();
    private final LongAdder inboundDispatched = new LongAdder();
    private final LongAdder outboundDispatched = new LongAdder();
    private final LongAdder bypassedUnlistened = new LongAdder();
    private final LongAdder cancelled = new LongAdder();
    private final LongAdder silentSent = new LongAdder();
    private final LongAdder totalDispatchNanos = new LongAdder();

    public void recordInboundDispatched() {
        inboundDispatched.increment();
    }

    public void recordOutboundDispatched() {
        outboundDispatched.increment();
    }

    public void recordBypassedUnlistened() {
        bypassedUnlistened.increment();
    }

    public void recordCancelled() {
        cancelled.increment();
    }

    public void recordSilentSent() {
        silentSent.increment();
    }

    public void recordDispatchNanos(long nanos) {
        if (nanos > 0L) {
            totalDispatchNanos.add(nanos);
        }
    }

    public long inboundDispatched() {
        return inboundDispatched.sum();
    }

    public long outboundDispatched() {
        return outboundDispatched.sum();
    }

    public long totalDispatched() {
        return inboundDispatched.sum() + outboundDispatched.sum();
    }

    public long bypassedUnlistened() {
        return bypassedUnlistened.sum();
    }

    public long cancelled() {
        return cancelled.sum();
    }

    public long silentSent() {
        return silentSent.sum();
    }

    public long totalSeen() {
        return totalDispatched() + bypassedUnlistened() + silentSent();
    }

    public double uptimeSeconds() {
        return Math.max(0.001D, (System.nanoTime() - startedAtNanos) / 1_000_000_000.0D);
    }

    public double dispatchedPerSecond() {
        return totalDispatched() / uptimeSeconds();
    }

    public double avgDispatchMicros() {
        long count = totalDispatched();
        return count <= 0L ? 0.0D : (totalDispatchNanos.sum() / 1_000.0D) / count;
    }

    public double cpuLoadPercent() {
        // Fraction of one core spent inside packet listener dispatch since start.
        double elapsedNanos = Math.max(1.0D, System.nanoTime() - startedAtNanos);
        return Math.min(100.0D, (totalDispatchNanos.sum() / elapsedNanos) * 100.0D);
    }

    public double bypassRatioPercent() {
        long seen = totalSeen();
        return seen <= 0L ? 0.0D : (bypassedUnlistened() * 100.0D) / seen;
    }

    public void reset() {
        inboundDispatched.reset();
        outboundDispatched.reset();
        bypassedUnlistened.reset();
        cancelled.reset();
        silentSent.reset();
        totalDispatchNanos.reset();
    }
}
