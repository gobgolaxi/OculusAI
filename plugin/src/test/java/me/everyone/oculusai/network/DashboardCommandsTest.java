package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DashboardCommandsTest {
    private final DashboardCommands dashboard = new DashboardCommands();
    private final ArrayList<Throwable> errors = new ArrayList<>();

    private JsonObject job() {
        var job = new JsonObject();
        job.addProperty("action", "about");
        job.addProperty("id", 42);
        return job;
    }

    @Test
    void retriesAfterSynchronousClaimAndFinishFailures() {
        dashboard.poll((path, body) -> { throw new IllegalStateException("claim"); },
                Runnable::run, action -> action, errors::add);
        dashboard.poll((path, body) -> {
            if (path.endsWith("/claim")) return CompletableFuture.completedFuture(job());
            throw new IllegalStateException("finish");
        }, Runnable::run, action -> action, errors::add);
        dashboard.poll((path, body) -> { throw new IllegalStateException("retry"); },
                Runnable::run, action -> action, errors::add);
        assertEquals(3, errors.size());
        assertEquals("retry", errors.get(2).getMessage());
    }

    @Test
    void blocksDuplicateClaimsUntilAcknowledged() {
        var finish = new CompletableFuture<JsonObject>();
        var requests = new ArrayList<String>();
        BiFunction<String, JsonObject, CompletableFuture<JsonObject>> post = (path, body) -> {
            requests.add(path);
            if (path.endsWith("/claim")) return CompletableFuture.completedFuture(job());
            assertEquals("42", body.get("command_id").getAsString());
            assertTrue(body.get("ok").getAsBoolean());
            assertEquals("about", body.get("output").getAsString());
            return finish;
        };
        Runnable poll = () -> dashboard.poll(post, Runnable::run, action -> action, errors::add);
        poll.run();
        poll.run();
        assertEquals(java.util.List.of("/plugin/commands/claim", "/plugin/commands/finish"), requests);
        finish.complete(null);
        poll.run();
        assertEquals(4, requests.size());
        assertTrue(errors.isEmpty());
    }
}
