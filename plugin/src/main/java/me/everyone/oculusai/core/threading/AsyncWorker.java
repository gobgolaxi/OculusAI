package me.everyone.oculusai.core.threading;

import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class AsyncWorker {

    private static final int HTTP_THREADS = 4;

    private final Logger logger;
    private final ScheduledExecutorService executor;
    private final ExecutorService httpExecutor;

    public AsyncWorker(Logger logger) {
        this.logger = logger;
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "OculusAI-Worker");
            thread.setDaemon(true);
            return thread;
        };
        AtomicInteger httpSeq = new AtomicInteger(1);
        ThreadFactory httpFactory = runnable -> {
            Thread thread = new Thread(runnable, "OculusAI-Http-" + httpSeq.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        this.executor = Executors.newSingleThreadScheduledExecutor(factory);
        this.httpExecutor = Executors.newFixedThreadPool(HTTP_THREADS, httpFactory);
    }

    public Executor executor() {
        return executor;
    }

    public Executor httpExecutor() {
        return httpExecutor;
    }

    public void execute(Runnable task) {
        executor.execute(guard(task));
    }

    public ScheduledFuture<?> schedule(Runnable task, long delay, TimeUnit unit) {
        return executor.schedule(guard(task), delay, unit);
    }

    public ScheduledFuture<?> repeat(Runnable task, long initialDelay, long period, TimeUnit unit) {
        return executor.scheduleWithFixedDelay(guard(task), initialDelay, period, unit);
    }

    public void shutdown() {
        shutdownPool(executor);
        shutdownPool(httpExecutor);
    }

    private void shutdownPool(ExecutorService pool) {
        pool.shutdown();
        try {
            if (!pool.awaitTermination(5L, TimeUnit.SECONDS)) {
                pool.shutdownNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
        }
    }

    private Runnable guard(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (Throwable failure) {
                logger.log(Level.SEVERE, "Uncaught worker failure", failure);
            }
        };
    }
}
