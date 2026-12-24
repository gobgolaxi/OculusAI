package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NetworkComponentsTest {
    @Test
    void cooldownNeverShortensAndReportsSkipsOnce() {
        var cooldown = new PredictionCooldown();
        cooldown.extendUntil(50);
        cooldown.extendUntil(30);
        assertEquals(10, cooldown.check(40).remainingMs());
        assertEquals(new PredictionCooldown.Check(0, true, 1), cooldown.check(50));
        assertFalse(cooldown.check(51).ended());
    }

    @Test
    void onlyAlertsIncludeWebhookPreference() {
        var reports = new EventReports((path, body) -> {
            assertEquals(path.equals("/events/alert"), body.has("notify_webhook"));
            return CompletableFuture.completedFuture(body);
        });
        reports.reportKick("p", "id", .9, 2, "detail");
        assertFalse(reports.reportAlert("p", "id", .9, 2, "detail", false).join()
                .get("notify_webhook").getAsBoolean());
    }

    @Test
    void pollsQueuedJobAndReturnsResult() {
        var calls = new ArrayList<String>();
        String id = "a".repeat(32);
        var result = new JsonObject();
        var jobs = new TrainingJobs(path -> HttpRequest.newBuilder(URI.create("https://example.test" + path)),
                request -> {
                    calls.add(request.method() + " " + request.uri().getPath());
                    var job = new JsonObject();
                    job.addProperty("job_id", id);
                    job.addProperty("status", calls.size() == 1 ? "queued" : "succeeded");
                    job.add("result", result);
                    return CompletableFuture.completedFuture(job);
                }, Runnable::run, () -> 0);
        assertSame(result, jobs.train().join());
        assertEquals(java.util.List.of("POST /train/jobs", "GET /train/jobs/" + id), calls);
    }

    @Test
    void missingNoteDoesNotHideTrainingFailure() {
        var job = new JsonObject();
        job.addProperty("job_id", "a".repeat(32));
        job.addProperty("status", "failed");
        var jobs = new TrainingJobs(path -> HttpRequest.newBuilder(URI.create("https://example.test" + path)),
                request -> CompletableFuture.completedFuture(job));
        var error = assertThrows(CompletionException.class, () -> jobs.train().join());
        assertEquals("Training failed", error.getCause().getMessage());
    }
}
