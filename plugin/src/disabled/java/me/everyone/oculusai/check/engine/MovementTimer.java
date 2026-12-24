package me.everyone.oculusai.check.engine;

/** Accessed under the owning CheckState lock. */
final class MovementTimer {
    private static final double INITIAL_MS = -1000.0;
    private static final double MAX_STALL_MS = 4000.0;
    private static final double TICK_MS = 50.0;
    private double balance = INITIAL_MS;
    private long previous;
    private boolean started;

    double record(long now, boolean exempt) {
        if (!started || exempt) {
            resetBalance();
            started = true;
        } else {
            double elapsed = Math.max(0.0, (now - previous) / 1_000_000.0);
            // Bound accumulated credit while allowing an entire stalled batch to arrive together.
            balance = Math.max(INITIAL_MS - MAX_STALL_MS, balance - elapsed) + TICK_MS;
        }
        previous = now;
        return balance;
    }

    double balanceMs() {
        return balance;
    }

    void resetBalance() {
        balance = INITIAL_MS;
    }

    void restart() {
        started = false;
        resetBalance();
    }

    void clearExcess() {
        balance = Math.min(0, balance);
    }
}
