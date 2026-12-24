package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;
import java.net.http.HttpRequest;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;

record TrainingJobs(Function<String, HttpRequest.Builder> requests,
                    Function<HttpRequest, CompletableFuture<JsonObject>> send,
                    Executor pollExecutor, LongSupplier clock) {
    private static final long TRAIN_TIMEOUT_MS = 30L * 60L * 1000L;

    TrainingJobs(Function<String, HttpRequest.Builder> requests,
                 Function<HttpRequest, CompletableFuture<JsonObject>> send) {
        this(requests, send, CompletableFuture.delayedExecutor(2L, TimeUnit.SECONDS), System::nanoTime);
    }

    public CompletableFuture<JsonObject> train() {
        HttpRequest request = requests.apply("/train/jobs")
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        long started = clock.getAsLong();
        return send.apply(request).thenCompose(job -> awaitTraining(job, started));
    }

    private CompletableFuture<JsonObject> awaitTraining(JsonObject job, long started) {
        if (job == null || !job.has("status") || !job.has("job_id")) {
            return CompletableFuture.completedFuture(null);
        }
        String state = job.get("status").getAsString();
        if ("succeeded".equals(state)) {
            return CompletableFuture.completedFuture(job.getAsJsonObject("result"));
        }
        if ("failed".equals(state) || "interrupted".equals(state)) {
            return CompletableFuture.failedFuture(new IllegalStateException(job.has("note") && job.get("note").isJsonPrimitive()
                    ? job.get("note").getAsString() : "Training " + state));
        }
        if ((!"queued".equals(state) && !"running".equals(state))
                || clock.getAsLong() - started >= TimeUnit.MILLISECONDS.toNanos(TRAIN_TIMEOUT_MS)) {
            return CompletableFuture.completedFuture(null);
        }
        String id = job.get("job_id").getAsString();
        if (!id.matches("[0-9a-f]{32}")) return CompletableFuture.completedFuture(null);
        return CompletableFuture.supplyAsync(() -> null,
                        pollExecutor)
                .thenCompose(ignored -> send.apply(requests.apply("/train/jobs/" + id).GET().build()))
                .thenCompose(next -> awaitTraining(next, started));
    }
}
