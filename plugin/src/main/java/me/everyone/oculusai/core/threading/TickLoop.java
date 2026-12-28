package me.everyone.oculusai.core.threading;

import me.everyone.oculusai.core.Platform;
import me.everyone.oculusai.core.Service;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.NavigableSet;
import java.util.TreeSet;
import me.everyone.oculusai.OculusAI;

public final class TickLoop implements Service {

    private final OculusAI plugin;
    private final LagGuard lagGuard = new LagGuard();
    private final Object queueLock = new Object();
    private final NavigableSet<Timer> timers = new TreeSet<>(Comparator
            .comparingLong((Timer timer) -> timer.due)
            .thenComparingLong(timer -> timer.order));
    // Only the global tick callback uses this list.
    private final ArrayList<Timer> ready = new ArrayList<>();
    private long nextOrder;
    private volatile long generation;
    private Platform.Cancellable task;
    private long tick;

    public TickLoop(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        synchronized (queueLock) {
            tick = 0L;
        }
        task = plugin.platform().globalRepeating(1L, 1L, this::runTick);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        synchronized (queueLock) {
            generation++;
            timers.clear();
        }
    }

    public Handle every(long periodTicks, Runnable action) {
        return every(periodTicks, periodTicks, action);
    }

    public Handle every(long initialDelayTicks, long periodTicks, Runnable action) {
        return schedule(Math.max(0L, initialDelayTicks), Math.max(1L, periodTicks), action);
    }

    public Handle after(long delayTicks, Runnable action) {
        return schedule(Math.max(0L, delayTicks), 0L, action);
    }

    public void runNow(Runnable action) {
        plugin.mainThread().run(action);
    }

    private Handle schedule(long delayTicks, long periodTicks, Runnable action) {
        synchronized (queueLock) {
            Timer timer = new Timer(tick + delayTicks, periodTicks, action, nextOrder++);
            timers.add(timer);
            return timer;
        }
    }

    public LagGuard lagGuard() {
        return lagGuard;
    }

    void runTick() {
        lagGuard.onTick();
        long now;
        long scheduledGeneration;
        synchronized (queueLock) {
            now = ++tick;
            scheduledGeneration = generation;
            while (!timers.isEmpty() && timers.first().due <= now) {
                ready.add(timers.pollFirst());
            }
        }

        // Preserve registration order when different timers fall on the same tick.
        if (ready.size() > 1) ready.sort(Comparator.comparingLong(timer -> timer.order));
        try {
            for (Timer timer : ready) {
                if (scheduledGeneration != generation) break;
                if (timer.cancelled) continue;
                try {
                    timer.action.run();
                } catch (Throwable failure) {
                    plugin.getLogger().log(java.util.logging.Level.SEVERE, "Uncaught tick task failure", failure);
                }
                if (timer.period > 0L) {
                    synchronized (queueLock) {
                        if (!timer.cancelled && scheduledGeneration == generation) {
                            timer.due = now + timer.period;
                            timers.add(timer);
                        }
                    }
                }
            }
        } finally {
            ready.clear();
        }
    }

    private final class Timer implements Handle {

        private final long period;
        private final long order;
        private final Runnable action;
        private long due;
        private volatile boolean cancelled;

        private Timer(long due, long period, Runnable action, long order) {
            this.order = order;
            this.due = due;
            this.period = period;
            this.action = action;
        }

        @Override
        public void cancel() {
            synchronized (queueLock) {
                cancelled = true;
                timers.remove(this);
            }
        }
    }

    public interface Handle {
        void cancel();
    }
}
