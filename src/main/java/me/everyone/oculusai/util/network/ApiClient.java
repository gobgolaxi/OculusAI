package me.everyone.oculusai.util.network;

import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

public final class ApiClient implements Service {

    private volatile boolean legacyReadiness;
    private volatile boolean httpReachable = true;
    private final AtomicBoolean reachable = new AtomicBoolean(true);
    private final AtomicInteger consecutiveHealthFailures = new AtomicInteger(0);
    private final AtomicLong throttledLoggedAt = new AtomicLong(0L);
    private final AtomicLong probes = new AtomicLong(0L);
    private static final long THROTTLE_LOG_INTERVAL_MS = 60_000L;
    private static final long PROBE_PERIOD_TICKS = 20L * 5L;
    private static final long PRESENCE_SAMPLE_TICKS = 20L * 5L;
    private static final int SETTINGS_EVERY_PROBES = 2;
    private static final int HEALTH_FAIL_THRESHOLD = 3;
    private static final long HEALTH_TIMEOUT_MS = 8_000L;
    private static final long CONNECT_TIMEOUT_MIN_MS = 5_000L;
    private static final long TRAIN_TIMEOUT_MS = 30L * 60L * 1000L;

    private static final long DATASET_TIMEOUT_MS = 60L * 1000L;

    private final OculusAI plugin;
    private HttpClient client;
    private ScheduledFuture<?> probeTask;
    private final AnalysisExclusions exclusions = new AnalysisExclusions();
    private volatile Set<Integer> serviceSchemas = Set.of();
    private volatile Boolean predictWantsTicks;
    private volatile boolean crystalModel;
    private volatile boolean sentinelModel;
    private volatile boolean hitsModel;
    private volatile String servicePlan = "";
    private volatile String serviceModel = "";
    private volatile List<ModelChoice> allowedModels = List.of(
            new ModelChoice("fast", "fast", "Oculus Fast", true),
            new ModelChoice("pro", "pro", "Oculus Pro", true));
    private volatile String activeModelId = "";
    private volatile String activeModelChoice = "";
    private volatile String activeModelName = "";
    private volatile boolean datasetAccess;
    private volatile boolean modelDemoted;
    private volatile int onlinePlayers;
    private volatile int analysedPlayers;
    private TickLoop.Handle presenceTask;
    private final AtomicBoolean commandInFlight = new AtomicBoolean();

    public ApiClient(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.max(CONNECT_TIMEOUT_MIN_MS, plugin.config().apiTimeoutMs())))
                .executor(plugin.worker().httpExecutor())
                .build();
        long period = PROBE_PERIOD_TICKS * 50L;
        probeTask = plugin.worker().repeat(this::probe, period, period, TimeUnit.MILLISECONDS);
        presenceTask = plugin.ticks().every(PRESENCE_SAMPLE_TICKS, this::samplePresence);
        refreshSettings();
    }

    @Override
    public void disable() {
        if (probeTask != null) {
            probeTask.cancel(false);
            probeTask = null;
        }
        if (presenceTask != null) {
            presenceTask.cancel();
            presenceTask = null;
        }
        onlinePlayers = 0;
        analysedPlayers = 0;
    }

    public record Prediction(double probability, String modelId) {}

    public CompletableFuture<Prediction> predict(UUID player, UUID combatId, Map<String, Double> features,
                                                 double[] ticks, int tickChannels) {
        JsonObject body = new JsonObject();
        JsonObject values = new JsonObject();
        features.forEach(values::addProperty);
        body.add("features", values);
        if (player != null) {
            body.addProperty("uuid", player.toString());
        }
        body.addProperty("combat_id", combatId.toString());
        String devModel = player == null ? "" : plugin.testServer().devModel(player);
        String arenaSession = player == null ? "" : plugin.testServer().arenaSession(player);
        body.addProperty("expected_model_id", devModel.isEmpty() ? activeModelId : devModel);
        if (ticks != null && ticks.length > 0 && tickChannels > 0) {
            JsonArray window = new JsonArray();
            for (double value : ticks) {
                window.add(value);
            }
            body.add("ticks", window);
            body.addProperty("tick_channels", tickChannels);
        }

        String endpoint = devModel.isEmpty() ? plugin.config().apiUrl() : plugin.config().arenaUrl();
        HttpRequest.Builder request = builder(endpoint, "/predict", plugin.config().apiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        if (!arenaSession.isEmpty() && endpoint.equals(plugin.config().arenaUrl())) {
            request.header("X-OculusAI-Arena-Session", arenaSession);
        }
        return send(request.build(), true).thenApply(response -> {
            if (response == null || !response.has("probability")) {
                return null;
            }
            String modelId = response.has("model_id") && !response.get("model_id").isJsonNull()
                    ? response.get("model_id").getAsString() : "";
            return new Prediction(response.get("probability").getAsDouble(), modelId);
        });
    }

    public boolean excluded(Player player) {
        return exclusions.matches(player);
    }

    public boolean predictWantsTicks() {
        Boolean wants = predictWantsTicks;
        return wants == null || wants;
    }

    public boolean crystalModel() {
        return crystalModel;
    }

    public boolean sentinelModel() {
        return sentinelModel;
    }

    public boolean hitsModel() {
        return hitsModel;
    }

    public CompletableFuture<Double> predictHits(UUID player, Map<String, Double> features) {
        JsonObject body = new JsonObject();
        JsonObject values = new JsonObject();
        features.forEach(values::addProperty);
        body.add("features", values);
        if (player != null) {
            body.addProperty("uuid", player.toString());
        }
        return postVoting("/predict/hits", body).thenApply(response -> {
            if (response == null || !response.has("probability")) {
                return null;
            }
            return response.get("probability").getAsDouble();
        });
    }

    public CompletableFuture<me.everyone.oculusai.detection.sentinel.SentinelVerdict> predictSentinel(
            UUID player, Map<String, Double> features) {
        JsonObject body = new JsonObject();
        JsonObject values = new JsonObject();
        features.forEach(values::addProperty);
        body.add("features", values);
        if (player != null) {
            body.addProperty("uuid", player.toString());
        }
        return postVoting("/predict/sentinel", body).thenApply(response -> {
            if (response == null || !response.has("probability")) {
                return null;
            }
            double prob = response.get("probability").getAsDouble();
            String label = response.has("label") && !response.get("label").isJsonNull()
                    ? response.get("label").getAsString() : "CLEAN";
            String modelId = response.has("model_id") && !response.get("model_id").isJsonNull()
                    ? response.get("model_id").getAsString() : "";
            List<String> reasons = new ArrayList<>();
            if (response.has("reasons") && response.get("reasons").isJsonArray()) {
                response.getAsJsonArray("reasons").forEach(el -> {
                    if (el.isJsonObject()) {
                        JsonObject obj = el.getAsJsonObject();
                        if (obj.has("label") && !obj.get("label").isJsonNull()) {
                            reasons.add(obj.get("label").getAsString());
                        } else if (obj.has("feature") && !obj.get("feature").isJsonNull()) {
                            reasons.add(obj.get("feature").getAsString());
                        }
                    } else if (el.isJsonPrimitive()) {
                        reasons.add(el.getAsString());
                    }
                });
            }
            return new me.everyone.oculusai.detection.sentinel.SentinelVerdict(
                    prob, label, reasons, modelId, System.currentTimeMillis());
        });
    }

    public CompletableFuture<Double> predictCrystal(UUID player, Map<String, Double> features,
                                                    double[] ticks, int tickChannels) {
        JsonObject body = new JsonObject();
        JsonObject values = new JsonObject();
        features.forEach(values::addProperty);
        body.add("features", values);
        if (player != null) {
            body.addProperty("uuid", player.toString());
        }
        JsonArray window = new JsonArray();
        for (double value : ticks) {
            window.add(value);
        }
        body.add("ticks", window);
        body.addProperty("tick_channels", tickChannels);
        return postVoting("/predict/crystal", body).thenApply(response ->
                response == null || !response.has("probability")
                        ? null : response.get("probability").getAsDouble());
    }

    public Set<Integer> serviceSchemas() {
        return serviceSchemas;
    }

    public String servicePlan() {
        return servicePlan;
    }

    public String serviceModel() {
        return serviceModel;
    }

    public boolean modelDemoted() {
        return modelDemoted;
    }

    private void samplePresence() {
        onlinePlayers = plugin.getServer().getOnlinePlayers().size();
        int analysing = 0;
        long stale = plugin.hudConfig().staleMs();
        for (PlayerData data : plugin.data().all()) {
            if (data.analysing(stale)) {
                analysing++;
            }
        }
        analysedPlayers = analysing;
        pollDashboardCommand();
    }

    private void pollDashboardCommand() {
        if (!plugin.getConfig().getBoolean("api.dashboard-commands", true)
                || plugin.config().apiKey().isBlank() || !commandInFlight.compareAndSet(false, true)) {
            return;
        }
        String key = plugin.config().apiKey();
        post("/plugin/commands/claim", new JsonObject()).whenComplete((job, failure) -> {
            if (failure != null || job == null || !job.has("id") || !job.has("action")) {
                commandInFlight.set(false);
                return;
            }
            plugin.platform().onGlobal(() -> {
                JsonObject result = new JsonObject();
                result.addProperty("command_id", job.get("id").getAsString());
                try {
                    if (!plugin.isEnabled() || !key.equals(plugin.config().apiKey())
                            || !plugin.getConfig().getBoolean("api.dashboard-commands", true)) {
                        throw new IllegalStateException("Dashboard commands are disabled or the key changed");
                    }
                    String output = switch (job.get("action").getAsString()) {
                        case "about" -> "OculusAI " + plugin.buildVersion() + " | "
                                + plugin.buildFlavour() + " | Model: " + activeModelName;
                        case "reload" -> {
                            plugin.reloadEverything();
                            yield "OculusAI configuration reloaded";
                        }
                        default -> throw new IllegalArgumentException("Unsupported dashboard command");
                    };
                    result.addProperty("ok", true);
                    result.addProperty("output", output);
                } catch (RuntimeException error) {
                    result.addProperty("ok", false);
                    result.addProperty("output", "Command rejected or failed; check the server log.");
                    plugin.getLogger().log(java.util.logging.Level.WARNING, "Dashboard command failed", error);
                }
                HttpRequest ack = builder("/plugin/commands/finish", key)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(result.toString())).build();
                send(ack, false).whenComplete((ignored, error) -> commandInFlight.set(false));
            });
        });
    }

    private String presenceQuery() {
        return "?players=" + onlinePlayers + "&analysing=" + analysedPlayers;
    }

    public record ModelChoice(String id, String command, String name, boolean allowed) {}

    public boolean datasetAccess() {
        return datasetAccess;
    }

    public String activeModelName() {
        return activeModelName;
    }

    public List<ModelChoice> allowedModels() {
        return allowedModels;
    }

    public String activeModelChoice() {
        return activeModelChoice;
    }

    public boolean acceptsModel(UUID player, String modelId) {
        String devModel = plugin.testServer().devModel(player);
        String expected = devModel.isEmpty() ? activeModelId : devModel;
        return modelId.isEmpty() || expected.isEmpty() || modelId.equals(expected);
    }

    private void updateActiveModel(JsonObject response, String idField, String choiceField, String nameField) {
        if (response.has(choiceField)) {
            activeModelChoice = response.get(choiceField).getAsString();
        }
        if (response.has(nameField)) {
            activeModelName = response.get(nameField).isJsonNull() ? "" : response.get(nameField).getAsString();
        }
        if (response.has(idField)) {
            String previous = activeModelId;
            activeModelId = response.get(idField).isJsonNull() ? "" : response.get(idField).getAsString();
            if (!previous.isEmpty() && !previous.equals(activeModelId)) {
                for (var data : plugin.data().all()) {
                    plugin.platform().onEntity(data.player(), () -> {
                        data.resetAimBuffer();
                        plugin.alerts().reset(data.uuid(), "aim");
                    });
                }
            }
        }
    }

    public CompletableFuture<Boolean> changeModel(ModelChoice choice) {
        JsonObject body = new JsonObject();
        body.addProperty("model_id", choice.id());
        return post("/plugin/model", body).thenApply(response -> {
            if (response == null || !response.has("model_id")) {
                refreshSettings();
                return false;
            }
            updateActiveModel(response, "model_id", "model_choice", "model_name");
            if (response.has("model_tier") && !response.get("model_tier").isJsonNull()) {
                serviceModel = response.get("model_tier").getAsString();
            } else {
                serviceModel = choice.id();
            }
            predictWantsTicks = response.get("predict_wants_ticks").getAsBoolean();
            plugin.mainThread().run(() -> plugin.testServer().refreshScoreboards());
            return true;
        });
    }

    private void refreshSettings() {
        send(builder("/plugin/dataset-access", plugin.config().datasetKey()).GET().build(), false)
                .thenAccept(response -> datasetAccess = response != null && response.has("allowed")
                        && response.get("allowed").getAsBoolean());
        get("/plugin/settings" + presenceQuery()).thenAccept(response -> {
            if (response == null) return;
            if (response.has("allowed_models")) {
                List<ModelChoice> choices = new ArrayList<>();
                response.getAsJsonArray("allowed_models").forEach(element -> {
                    JsonObject choice = element.getAsJsonObject();
                    choices.add(new ModelChoice(choice.get("id").getAsString(),
                            choice.get("command").getAsString(), choice.get("name").getAsString(),
                            !choice.has("allowed") || choice.get("allowed").getAsBoolean()));
                });
                if (!choices.isEmpty()) {
                    allowedModels = List.copyOf(choices);
                }
            }
            String prevChoice = activeModelChoice;
            String prevName = activeModelName;
            String prevTier = serviceModel;
            updateActiveModel(response, "active_model_id", "active_model_choice", "active_model_name");
            if (response.has("feature_versions")) {
                Set<Integer> schemas = new java.util.LinkedHashSet<>();
                response.getAsJsonArray("feature_versions").forEach(element -> {
                    try {
                        schemas.add(element.getAsInt());
                    } catch (RuntimeException notANumber) {
                    }
                });
                serviceSchemas = Set.copyOf(schemas);
            }
            if (response.has("plan")) {
                servicePlan = response.get("plan").getAsString();
            }
            if (response.has("model_tier")) {
                serviceModel = response.get("model_tier").getAsString();
            }
            if (!prevChoice.equals(activeModelChoice)
                    || !prevName.equals(activeModelName)
                    || !prevTier.equals(serviceModel)) {
                plugin.mainThread().run(() -> plugin.testServer().refreshScoreboards());
            }
            modelDemoted = response.has("model_demoted")
                    && response.get("model_demoted").getAsBoolean();
            predictWantsTicks = response.has("predict_wants_ticks")
                    && response.get("predict_wants_ticks").getAsBoolean();
            crystalModel = response.has("crystal_model")
                    && response.get("crystal_model").getAsBoolean();
            sentinelModel = response.has("sentinel_model")
                    && response.get("sentinel_model").getAsBoolean();
            hitsModel = response.has("hits_model")
                    && response.get("hits_model").getAsBoolean();
            exclusions.update(response);
        });
    }

    public record CaptureResult(int status, JsonObject response, String detail) {
        public boolean confirms(java.util.UUID captureId) {
            if (response == null || captureId == null) return false;
            var acknowledged = response.get("capture_id");
            return acknowledged != null && acknowledged.isJsonPrimitive()
                    && acknowledged.getAsJsonPrimitive().isString()
                    && captureId.toString().equals(acknowledged.getAsString());
        }

        public boolean rejected() {
            return status == 400 || status == 409 || status == 413 || status == 415 || status == 422;
        }
    }

    public CompletableFuture<CaptureResult> addSamples(UploadQueue.Batch batch) {
        JsonObject body = CapturePayload.encode(batch);
        HttpRequest request = datasetRequest("/samples", body);
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    int status = response.statusCode();
                    JsonObject json = status / 100 == 2
                            ? new JsonParser().parse(response.body()).getAsJsonObject() : null;
                    return new CaptureResult(status, json, abbreviate(response.body()));
                })
                .exceptionally(failure -> new CaptureResult(0, null, failure.getClass().getSimpleName()));
    }

    public CompletableFuture<JsonObject> removeSamples(String label, String uuid) {
        JsonObject body = new JsonObject();
        body.addProperty("label", label);
        body.addProperty("uuid", uuid);
        return postDataset("/samples/remove", body);
    }

    public CompletableFuture<JsonObject> sessions() {
        return get("/sessions");
    }

    public CompletableFuture<JsonObject> toggleSession(String id) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        return post("/sessions/toggle", body);
    }

    public CompletableFuture<JsonObject> train() {
        String key = plugin.config().datasetKey();
        HttpRequest request = builder("/train/jobs", key)
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .POST(HttpRequest.BodyPublishers.ofString("{}"))
                .build();
        long started = System.nanoTime();
        return send(request, false).thenCompose(job -> awaitTraining(job, key, started));
    }

    private CompletableFuture<JsonObject> awaitTraining(JsonObject job, String key, long started) {
        if (job == null || !job.has("status") || !job.has("job_id")) {
            return CompletableFuture.completedFuture(null);
        }
        String state = job.get("status").getAsString();
        if ("succeeded".equals(state)) {
            return CompletableFuture.completedFuture(job.getAsJsonObject("result"));
        }
        if ("failed".equals(state) || "interrupted".equals(state)) {
            return CompletableFuture.failedFuture(new IllegalStateException(job.get("note").getAsString()));
        }
        if ((!"queued".equals(state) && !"running".equals(state))
                || System.nanoTime() - started >= TimeUnit.MILLISECONDS.toNanos(TRAIN_TIMEOUT_MS)) {
            return CompletableFuture.completedFuture(null);
        }
        String id = job.get("job_id").getAsString();
        if (!id.matches("[0-9a-f]{32}")) return CompletableFuture.completedFuture(null);
        return CompletableFuture.supplyAsync(() -> null,
                        CompletableFuture.delayedExecutor(2L, TimeUnit.SECONDS))
                .thenCompose(ignored -> send(builder("/train/jobs/" + id, key).GET().build(), false))
                .thenCompose(next -> awaitTraining(next, key, started));
    }

    public CompletableFuture<JsonObject> removeSession(String id) {
        JsonObject body = new JsonObject();
        body.addProperty("id", id);
        return post("/sessions/remove", body);
    }

    public CompletableFuture<JsonObject> latestBuild(String flavour) {
        String path = "/plugin/latest?flavour="
                + java.net.URLEncoder.encode(flavour, java.nio.charset.StandardCharsets.UTF_8);
        return send(builder(path, plugin.config().apiKey()).GET().build(), false);
    }

    public CompletableFuture<JsonObject> uploadReplay(JsonObject replay) {
        HttpRequest.Builder builder = builder("/replays", plugin.config().apiKey())
                .timeout(Duration.ofMillis(Math.max(plugin.config().apiTimeoutMs(),
                        DATASET_TIMEOUT_MS)))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(replay.toString()));
        return send(builder.build(), false);
    }

    public CompletableFuture<JsonObject> status() {
        return get("/status");
    }

    public CompletableFuture<JsonObject> reportKick(String player, String uuid,
                                                   double probability, double buffer,
                                                   String detail) {
        JsonObject body = new JsonObject();
        body.addProperty("player", player);
        body.addProperty("uuid", uuid);
        body.addProperty("probability", probability);
        body.addProperty("buffer", buffer);
        body.addProperty("detail", detail);
        return post("/events/kick", body);
    }

    public CompletableFuture<JsonObject> reportAlert(String player, String uuid,
                                                     double probability, double buffer, String detail,
                                                     boolean notifyWebhook) {
        JsonObject body = new JsonObject();
        body.addProperty("player", player);
        body.addProperty("uuid", uuid);
        body.addProperty("probability", probability);
        body.addProperty("buffer", buffer);
        body.addProperty("detail", detail);
        body.addProperty("notify_webhook", notifyWebhook);
        return post("/events/alert", body);
    }

    public CompletableFuture<JsonObject> reportPlayer(String player, String uuid,
                                                      String detail, String by) {
        JsonObject body = new JsonObject();
        body.addProperty("player", player);
        body.addProperty("uuid", uuid);
        body.addProperty("detail", detail);
        body.addProperty("by", by);
        return post("/events/report", body);
    }

    public CompletableFuture<JsonObject> linkStart(String server, String version) {
        JsonObject body = new JsonObject();
        body.addProperty("server", server);
        body.addProperty("version", version);
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(plugin.config().apiUrl() + "/link/start"))
                .timeout(Duration.ofMillis(plugin.config().apiTimeoutMs()))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        return send(builder.build(), false);
    }

    public CompletableFuture<JsonObject> linkStatus(String token) {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(plugin.config().apiUrl() + "/link/status/" + token))
                .timeout(Duration.ofMillis(plugin.config().apiTimeoutMs()))
                .GET()
                .build();
        return send(request, false);
    }

    public CompletableFuture<JsonObject> arenaLogin(boolean start, JsonObject body) {
        String path = start ? "/plugin/arena/start" : "/plugin/arena/profile";
        HttpRequest request = builder(plugin.config().arenaUrl(), path, plugin.config().apiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        return send(request, false);
    }

    private CompletableFuture<JsonObject> post(String path, JsonObject body) {
        HttpRequest.Builder builder = builder(path, plugin.config().apiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        return send(builder.build(), false);
    }

    private CompletableFuture<JsonObject> postVoting(String path, JsonObject body) {
        HttpRequest.Builder builder = builder(path, plugin.config().apiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        return send(builder.build(), true);
    }

    private CompletableFuture<JsonObject> postDataset(String path, JsonObject body) {
        return send(datasetRequest(path, body), false);
    }

    private HttpRequest datasetRequest(String path, JsonObject body) {
        HttpRequest.Builder builder = builder(path, plugin.config().datasetKey())
                .timeout(Duration.ofMillis(Math.max(plugin.config().apiTimeoutMs(),
                        DATASET_TIMEOUT_MS)))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        return builder.build();
    }

    private CompletableFuture<JsonObject> get(String path) {
        return send(builder(path, plugin.config().apiKey()).GET().build(), false);
    }

    private void probe() {
        if (probes.getAndIncrement() % SETTINGS_EVERY_PROBES == 0) {
            refreshSettings();
        }
        HttpRequest request = builder("/ready", "").GET().build();
        client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, failure) -> {
            httpReachable = failure == null;
            if (failure != null) {
                recordInferenceAvailability(false);
                return;
            }
            int status = response.statusCode();
            if (status == 404 || (status == 200 && response.headers().firstValue("Content-Type")
                    .orElse("").startsWith("text/html"))) {
                legacyReadiness = true;
                return;
            }
            legacyReadiness = false;
            boolean ready = false;
            if (status == 200) {
                try {
                    var value = new JsonParser().parse(response.body()).getAsJsonObject().get("ready");
                    ready = value != null && value.isJsonPrimitive()
                            && value.getAsJsonPrimitive().isBoolean() && value.getAsBoolean();
                } catch (RuntimeException invalidResponse) {
                    plugin.getLogger().fine("Invalid readiness response");
                }
            }
            recordInferenceAvailability(ready);
        });
    }

    private void recordInferenceAvailability(boolean available) {
        if (available) {
            consecutiveHealthFailures.set(0);
            markReachable(true);
        } else if (consecutiveHealthFailures.incrementAndGet() >= HEALTH_FAIL_THRESHOLD) {
            markReachable(false);
        }
    }

    private HttpRequest.Builder builder(String path, String key) {
        return builder(plugin.config().apiUrl(), path, key);
    }

    private HttpRequest.Builder builder(String endpoint, String path, String key) {
        long timeoutMs = path.endsWith("/ready")
                ? Math.max(HEALTH_TIMEOUT_MS, plugin.config().apiTimeoutMs())
                : plugin.config().apiTimeoutMs();
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(endpoint + path))
                .timeout(Duration.ofMillis(timeoutMs));
        if (key != null && !key.isBlank()) {
            builder.header("X-OculusAI-Key", key);
        }
        return builder;
    }

    private CompletableFuture<JsonObject> send(HttpRequest request, boolean votes) {

        final boolean inference = votes && request.uri().getPath().endsWith("/predict");
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .orTimeout(request.timeout().orElse(Duration.ofMillis(plugin.config().apiTimeoutMs())).toMillis()
                        + 1000L, TimeUnit.MILLISECONDS)
                .thenApply(response -> {
                    if (inference && !legacyReadiness && response.statusCode() >= 500) {
                        recordInferenceAvailability(false);
                    }
                    if (response.statusCode() == 429) {
                        noteThrottled(response.body());
                        return null;
                    }
                    if (response.statusCode() == 409 && request.uri().getPath().endsWith("/predict")) {
                        refreshSettings();
                        return null;
                    }
                    if (response.statusCode() == 422 && request.uri().getPath().endsWith("/predict")
                            && response.body() != null
                            && (response.body().contains("тик") || response.body().contains("tick"))) {
                        predictWantsTicks = Boolean.TRUE;
                    }
                    if (response.statusCode() / 100 != 2) {
                        plugin.getLogger().warning("Service answered " + response.statusCode()
                                + " for " + request.uri().getPath() + ": "
                                + abbreviate(response.body()));
                        if (response.statusCode() == 403
                                && response.body() != null
                                && response.body().contains("\"001\"")) {
                            plugin.getLogger().warning("The service does not accept this key"
                                    + " from this address: the server address in the panel is not"
                                    + " the one this server connects from. /oai connect rebinds it.");
                        }
                        return null;
                    }
                    JsonObject parsed = new JsonParser().parse(response.body()).getAsJsonObject();
                    if (inference && parsed.has("probability")) recordInferenceAvailability(true);
                    return parsed;
                })
                .exceptionally(throwable -> {
                    if (inference && !legacyReadiness) recordInferenceAvailability(false);
                    return null;
                });
    }

    private void noteThrottled(String body) {
        long now = System.currentTimeMillis();
        long last = throttledLoggedAt.get();
        if (now - last < THROTTLE_LOG_INTERVAL_MS || !throttledLoggedAt.compareAndSet(last, now)) {
            return;
        }
        plugin.getLogger().warning("Service is rate limiting this key: " + abbreviate(body)
                + " (checks are skipped while over the limit)");
    }

    private void markReachable(boolean value) {
        if (reachable.getAndSet(value) == value) {
            return;
        }
        if (value) {
            plugin.getLogger().info("Service at " + plugin.config().apiUrl() + " is ready for inference again");
        } else {
            plugin.getLogger().warning("Service at " + plugin.config().apiUrl()
                    + " is not ready for inference; analysis is paused");
        }
    }

    private String abbreviate(String body) {
        if (body == null) {
            return "";
        }
        String trimmed = body.strip();
        return trimmed.length() <= 200 ? trimmed : trimmed.substring(0, 197) + "...";
    }

    public boolean reachable() {
        return legacyReadiness ? httpReachable : reachable.get();
    }
}
