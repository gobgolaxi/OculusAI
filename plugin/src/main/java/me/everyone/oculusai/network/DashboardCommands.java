package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;

final class DashboardCommands {
    private final AtomicBoolean busy = new AtomicBoolean();

    void poll(BiFunction<String, JsonObject, CompletableFuture<JsonObject>> post,
              Executor global, Function<String, String> execute, Consumer<Throwable> log) {
        if (!busy.compareAndSet(false, true)) return;
        try {
            post.apply("/plugin/commands/claim", new JsonObject())
                    .thenCompose(job -> {
                        if (job == null || !job.has("id") || !job.get("id").isJsonPrimitive()
                                || !job.has("action") || !job.get("action").isJsonPrimitive()) {
                            return CompletableFuture.completedFuture(null);
                        }
                        return CompletableFuture.supplyAsync(() -> result(job, execute, log), global)
                                .thenCompose(body -> post.apply("/plugin/commands/finish", body));
                    })
                    .whenComplete((ignored, error) -> {
                        busy.set(false);
                        if (error != null) log.accept(error);
                    });
        } catch (RuntimeException error) {
            busy.set(false);
            log.accept(error);
        }
    }

    private JsonObject result(JsonObject job, Function<String, String> execute, Consumer<Throwable> log) {
        JsonObject result = new JsonObject();
        result.addProperty("command_id", job.get("id").getAsString());
        try {
            String output = execute.apply(job.get("action").getAsString());
            result.addProperty("ok", true);
            result.addProperty("output", output);
        } catch (RuntimeException error) {
            result.addProperty("ok", false);
            result.addProperty("output", "Command rejected or failed; check the server log.");
            log.accept(error);
        }
        return result;
    }
}
