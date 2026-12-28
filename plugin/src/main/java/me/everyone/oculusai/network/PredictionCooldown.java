package me.everyone.oculusai.network;

/** One instance per prediction route. Update the deadline and skip count together. */
final class PredictionCooldown {
    record Check(long remainingMs, boolean ended, long skipped) {}

    private static final Check READY = new Check(0, false, 0);
    private long until;
    private long skipped;

    synchronized void extendUntil(long deadline) {
        until = Math.max(until, deadline);
    }

    synchronized Check check(long now) {
        if (until == 0) return READY;
        if (now < until) return new Check(until - now, false, ++skipped);
        Check result = new Check(0, true, skipped);
        until = 0;
        skipped = 0;
        return result;
    }
}
