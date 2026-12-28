package me.everyone.oculusai.network;

import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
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
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

public final class ApiClient implements Service {

    private volatile boolean legacyReadiness;
    private volatile boolean httpReachable = true;
    private final AtomicBoolean reachable = new AtomicBoolean(true);
    private final AtomicInteger consecutiveHealthFailures = new AtomicInteger(0);
    private final AtomicLong probes = new AtomicLong(0L);
    private static final long PROBE_PERIOD_TICKS = 20L * 5L;
    private static final long PRESENCE_SAMPLE_TICKS = 20L * 5L;
    private static final int SETTINGS_EVERY_PROBES = 2;
    private static final int HEALTH_FAIL_THRESHOLD = 3;
    private static final long HEALTH_TIMEOUT_MS = 8_000L;
    private static final long CONNECT_TIMEOUT_MIN_MS = 5_000L;


    private static final long DATASET_TIMEOUT_MS = 60L * 1000L;
    private static final long RATE_LIMIT_COOLDOWN_MS = 15_000L;

    private final OculusAI plugin;
    private volatile HttpClient client;
    private ScheduledFuture<?> probeTask;
    private final ApiServiceState serviceState = new ApiServiceState();
    private volatile int onlinePlayers;
    private volatile int analysedPlayers;
    private TickLoop.Handle presenceTask;
    private final DashboardCommands dashboard = new DashboardCommands();
    private final AtomicBoolean settingsRefreshing = new AtomicBoolean();
    private final AtomicBoolean probeInFlight = new AtomicBoolean();
    private final Map<String, Long> diagnosticTimes = new java.util.concurrent.ConcurrentHashMap<>();
    private final AtomicLong failures = new AtomicLong();
    private final AtomicLong timeouts = new AtomicLong();
    private final long[] predictLatencyMs = new long[64];
    private int latencyHead;
    private int latencyCount;
    private final EventReports events = new EventReports(this::post);
    private final Map<String, PredictionCooldown> predictionCooldowns = new java.util.concurrent.ConcurrentHashMap<>();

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
        loadCachedSettings();
        refreshSettings();
    }

    private java.nio.file.Path settingsCachePath() {
        return plugin.getDataFolder().toPath().resolve(".settings-cache.json");
    }

    private void loadCachedSettings() {
        try {
            java.nio.file.Path path = settingsCachePath();
            if (!java.nio.file.Files.isRegularFile(path)) return;
            String raw = java.nio.file.Files.readString(path, java.nio.charset.StandardCharsets.UTF_8);
            var parsed = new JsonParser().parse(raw);
            if (parsed.isJsonObject()) {
                serviceState.applySettings(parsed.getAsJsonObject());
            }
        } catch (Throwable ignored) {
        }
    }

    private void saveCachedSettings(JsonObject response) {
        try {
            java.nio.file.Path path = settingsCachePath();
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path, response.toString(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
        }
    }

    private void recordPredictLatency(long elapsedMs) {
        synchronized (predictLatencyMs) {
            predictLatencyMs[latencyHead] = Math.max(0L, elapsedMs);
            latencyHead = (latencyHead + 1) % predictLatencyMs.length;
            if (latencyCount < predictLatencyMs.length) {
                latencyCount++;
            }
        }
    }

    public long latencyPercentile(int pct) {
        long[] copy;
        synchronized (predictLatencyMs) {
            if (latencyCount == 0) return -1L;
            copy = java.util.Arrays.copyOf(predictLatencyMs, latencyCount);
        }
        java.util.Arrays.sort(copy);
        int idx = Math.min(copy.length - 1, Math.max(0, (copy.length * pct) / 100));
        return copy[idx];
    }

    public long failuresCount() {
        return failures.get();
    }

    public long timeoutsCount() {
        return timeouts.get();
    }

    public int onlinePlayers() {
        return onlinePlayers;
    }

    public int analysedPlayers() {
        return analysedPlayers;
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

    @Override
    public void reload() {
        predictionCooldowns.clear();
        refreshSettings();
    }

    public record Prediction(double probability, String modelId) {}

    private static void appendJsonString(StringBuilder sb, String value) {
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == '"' || ch == '\\') {
                sb.append('\\').append(ch);
            } else {
                sb.append(ch);
            }
        }
        sb.append('"');
    }

    private static void appendFeatures(StringBuilder sb, Map<String, Double> features) {
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, Double> entry : features.entrySet()) {
            if (!first) sb.append(',');
            first = false;
            appendJsonString(sb, entry.getKey());
            sb.append(':');
            Double val = entry.getValue();
            sb.append(val != null && Double.isFinite(val) ? val.doubleValue() : 0.0D);
        }
        sb.append('}');
    }

    private static void appendTicks(StringBuilder sb, double[] ticks) {
        sb.append('[');
        for (int i = 0; i < ticks.length; i++) {
            if (i > 0) sb.append(',');
            double v = ticks[i];
            sb.append(Double.isFinite(v) ? v : 0.0D);
        }
        sb.append(']');
    }

    public CompletableFuture<Prediction> predict(UUID player, UUID combatId, Map<String, Double> features,
                                                 double[] ticks, int tickChannels, java.util.function.Consumer<String> failureReason) {
        String devModel = player == null ? "" : plugin.testServer().devModel(player);
        String arenaSession = player == null ? "" : plugin.testServer().arenaSession(player);
        String expectedModel = devModel.isEmpty() ? serviceState.activeModelId() : devModel;
        int cap = 160 + features.size() * 28 + (ticks != null ? ticks.length * 10 : 0);
        StringBuilder sb = new StringBuilder(cap);
        sb.append("{\"features\":");
        appendFeatures(sb, features);
        if (player != null) {
            sb.append(",\"uuid\":");
            appendJsonString(sb, player.toString());
        }
        sb.append(",\"combat_id\":");
        appendJsonString(sb, combatId.toString());
        sb.append(",\"expected_model_id\":");
        appendJsonString(sb, expectedModel);
        if (ticks != null && ticks.length > 0 && tickChannels > 0) {
            sb.append(",\"ticks\":");
            appendTicks(sb, ticks);
            sb.append(",\"tick_channels\":").append(tickChannels);
        }
        sb.append('}');

        String endpoint = devModel.isEmpty() ? plugin.config().apiUrl() : plugin.config().arenaUrl();
        HttpRequest.Builder request = builder(endpoint, "/predict", plugin.config().apiKey())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(sb.toString()));
        if (!arenaSession.isEmpty() && endpoint.equals(plugin.config().arenaUrl())) {
            request.header("X-OculusAI-Arena-Session", arenaSession);
        }
        return send(request.build(), true, failureReason).thenApply(response -> {
            if (response == null || !response.has("probability")) {
                return null;
            }
            String modelId = response.has("model_id") && !response.get("model_id").isJsonNull()
                    ? response.get("model_id").getAsString() : "";
            return new Prediction(response.get("probability").getAsDouble(), modelId);
        });
    }

    public boolean excluded(Player player) {
        return serviceState.excluded(player);
    }

    public int predictWindowTicks(int fallback) {
        return serviceState.predictWindowTicks(fallback);
    }

    public boolean predictWantsTicks() {
        return serviceState.predictWantsTicks();
    }

    public boolean crystalModel() {
        return serviceState.crystalModel();
    }

    public boolean hitsModel() {
        return serviceState.hitsModel();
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
        return serviceState.serviceSchemas();
    }

    public String servicePlan() {
        return serviceState.servicePlan();
    }

    public String serviceModel() {
        return serviceState.serviceModel();
    }

    public boolean modelDemoted() {
        return serviceState.modelDemoted();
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
        String key = plugin.config().apiKey();
        String endpoint = plugin.config().apiUrl();
        if (key.isBlank() || !plugin.getConfig().getBoolean("api.dashboard-commands", true)) return;

        dashboard.poll((path, body) -> send(builder(endpoint, path, key)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), false),
                plugin.platform()::onGlobal, action -> {
                    if (!plugin.isEnabled() || !key.equals(plugin.config().apiKey())
                            || !endpoint.equals(plugin.config().apiUrl())
                            || !plugin.getConfig().getBoolean("api.dashboard-commands", true)) {
                        throw new IllegalStateException("Dashboard disabled or API configuration changed");
                    }
                    return switch (action) {
                        case "about" -> "OculusAI " + plugin.buildVersion() + " | "
                                + plugin.buildFlavour() + " | Model: "
                                + (serviceState.activeModelName().isBlank()
                                        ? serviceState.activeModelChoice()
                                        : serviceState.activeModelName());
                        case "reload" -> {
                            plugin.reloadEverything();
                            yield "OculusAI configuration reloaded";
                        }
                        default -> throw new IllegalArgumentException("Unsupported dashboard command");
                    };
                }, error -> plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "Dashboard command failed", error));
    }

    private String presenceQuery() {
        return presenceQuery(onlinePlayers, analysedPlayers, plugin.buildVersion());
    }

    static String presenceQuery(int players, int analysing, String version) {
        return "?players=" + players + "&analysing=" + analysing + "&version="
                + java.net.URLEncoder.encode(version == null ? "" : version, java.nio.charset.StandardCharsets.UTF_8);
    }

    public record ModelChoice(String id, String command, String name, boolean allowed) {}

    public boolean datasetAccess() {
        return serviceState.datasetAccess();
    }

    public String activeModelName() {
        return serviceState.activeModelName();
    }

    public long planExpiresInSeconds() {
        return serviceState.planExpiresInSeconds();
    }

    public String planUntil() {
        return serviceState.planUntil();
    }

    private static final long EXPIRY_WARN_WINDOW_SECONDS = 3L * 24L * 3600L;
    private static final long EXPIRY_REMINDER_COOLDOWN_MS = 3L * 3600L * 1000L;
    private static final long EXPIRY_URGENT_COOLDOWN_MS = 3600L * 1000L;
    private volatile long lastExpiryBroadcastMs;
    private final java.util.Map<UUID, Long> lastExpiryNotified = new java.util.concurrent.ConcurrentHashMap<>();

    private void maybeBroadcastExpiryReminder() {
        long secs = serviceState.planExpiresInSeconds();
        if (secs <= 0L || secs > EXPIRY_WARN_WINDOW_SECONDS) {
            return;
        }
        long now = System.currentTimeMillis();
        long cooldown = secs <= 86400L ? EXPIRY_URGENT_COOLDOWN_MS : EXPIRY_REMINDER_COOLDOWN_MS;
        if (now - lastExpiryBroadcastMs < cooldown) {
            return;
        }
        lastExpiryBroadcastMs = now;
        plugin.mainThread().run(() -> {
            for (org.bukkit.entity.Player player : org.bukkit.Bukkit.getOnlinePlayers()) {
                if (canReceiveExpiryNotice(player)) {
                    lastExpiryNotified.put(player.getUniqueId(), now);
                    sendExpiryNotice(player, secs);
                }
            }
        });
    }

    public void notifyExpiryOnJoin(org.bukkit.entity.Player player) {
        if (player == null || !player.isOnline() || !canReceiveExpiryNotice(player)) {
            return;
        }
        long secs = serviceState.planExpiresInSeconds();
        if (secs <= 0L || secs > EXPIRY_WARN_WINDOW_SECONDS) {
            return;
        }
        long now = System.currentTimeMillis();
        long cooldown = secs <= 86400L ? EXPIRY_URGENT_COOLDOWN_MS : EXPIRY_REMINDER_COOLDOWN_MS;
        Long prev = lastExpiryNotified.get(player.getUniqueId());
        if (prev != null && now - prev < cooldown) {
            return;
        }
        lastExpiryNotified.put(player.getUniqueId(), now);
        sendExpiryNotice(player, secs);
    }

    private static boolean canReceiveExpiryNotice(org.bukkit.entity.Player player) {
        return player.isOp()
                || player.hasPermission("oculusai.admin")
                || player.hasPermission("oculusai.alerts")
                || player.hasPermission("oculusai.connect");
    }

    private void sendExpiryNotice(org.bukkit.entity.Player player, long secondsLeft) {
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        String plan = serviceState.servicePlan();
        String planTag = plan.isBlank() ? "" : " (" + plan.toUpperCase(java.util.Locale.ROOT) + ")";
        String remaining = formatRemaining(secondsLeft, ru);
        String profileUrl = plugin.config().site().replaceAll("/+$", "") + "/dashboard";

        String line1 = plugin.config().prefix() + me.everyone.oculusai.core.text.Msg.parse(ru
                ? "<yellow>Скоро закончится подписка OculusAI<white>" + planTag
                        + "<yellow> (осталось <white>" + remaining + "<yellow>)."
                : "<yellow>Your OculusAI subscription<white>" + planTag
                        + " <yellow>expires soon (<white>" + remaining + " <yellow>left).");
        player.sendMessage(line1);

        String linkText = plugin.config().prefix() + me.everyone.oculusai.core.text.Msg.parse(
                plugin.theme().resolveAccent(ru
                        ? "<gray>Продлить её можно в профиле: <accent><u>" + profileUrl
                        : "<gray>Renew it in your profile: <accent><u>" + profileUrl));
        net.md_5.bungee.api.chat.TextComponent link = new net.md_5.bungee.api.chat.TextComponent(
                net.md_5.bungee.api.chat.TextComponent.fromLegacyText(linkText));
        link.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                net.md_5.bungee.api.chat.ClickEvent.Action.OPEN_URL, profileUrl));
        link.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT,
                new net.md_5.bungee.api.chat.hover.content.Text(
                        net.md_5.bungee.api.chat.TextComponent.fromLegacyText(
                                ru ? "§7Открыть профиль OculusAI" : "§7Open OculusAI profile"))));
        player.spigot().sendMessage(link);
    }

    private static String formatRemaining(long seconds, boolean ru) {
        long days = seconds / 86400L;
        long hours = (seconds % 86400L) / 3600L;
        long minutes = Math.max(1L, (seconds % 3600L) / 60L);
        if (days > 0L) {
            return ru
                    ? (hours > 0L ? days + " дн. " + hours + " ч." : days + " дн.")
                    : (hours > 0L ? days + "d " + hours + "h" : days + "d");
        }
        if (hours > 0L) {
            return ru ? hours + " ч. " + minutes + " мин." : hours + "h " + minutes + "m";
        }
        return ru ? minutes + " мин." : minutes + "m";
    }

    public List<ModelChoice> allowedModels() {
        return serviceState.allowedModels();
    }

    public String activeModelChoice() {
        return serviceState.activeModelChoice();
    }

    public boolean acceptsModel(UUID player, String modelId) {
        String devModel = plugin.testServer().devModel(player);
        String expected = devModel.isEmpty() ? serviceState.activeModelId() : devModel;
        return modelId.isEmpty() || expected.isEmpty() || modelId.equals(expected);
    }

    private void resetAimBuffersForModelChange() {
        for (var data : plugin.data().all()) {
            plugin.platform().onEntity(data.player(), () -> {
                data.resetAimBuffer();
                plugin.alerts().reset(data.uuid(), "aim");
            });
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
            if (serviceState.updateActiveModel(response, "model_id", "model_choice", "model_name")) {
                resetAimBuffersForModelChange();
            }
            if (response.has("model_tier") && !response.get("model_tier").isJsonNull()) {
                serviceState.serviceModel(response.get("model_tier").getAsString());
            } else {
                serviceState.serviceModel(choice.id());
            }
            serviceState.updatePredictionWindow(response);
            if (response.has("predict_wants_ticks") && !response.get("predict_wants_ticks").isJsonNull()) {
                serviceState.predictWantsTicks(response.get("predict_wants_ticks").getAsBoolean());
            }
            plugin.mainThread().run(() -> plugin.testServer().refreshScoreboards());
            return true;
        });
    }

    private void refreshSettings() {
        if (!settingsRefreshing.compareAndSet(false, true)) {
            return;
        }
        try {
            send(builder("/plugin/dataset-access", plugin.config().datasetKey()).GET().build(), false)
                    .thenAccept(response -> serviceState.datasetAccess(response != null && response.has("allowed")
                            && !response.get("allowed").isJsonNull()
                            && response.get("allowed").getAsBoolean()));
            get("/plugin/settings" + presenceQuery()).whenComplete((response, failure) -> {
                try {
                    if (failure != null || response == null) return;
                    ApiServiceState.SettingsUpdate update = serviceState.applySettings(response);
                    saveCachedSettings(response);
                    if (update.modelIdChanged()) {
                        resetAimBuffersForModelChange();
                    }
                    if (update.modelDisplayChanged()) {
                        plugin.mainThread().run(() -> plugin.testServer().refreshScoreboards());
                    }
                    if (update.newlyDemoted()) {
                        plugin.getLogger().warning("Server plan downgraded; switched to "
                                + (serviceState.activeModelName().isBlank()
                                        ? serviceState.serviceModel()
                                        : serviceState.activeModelName())
                                + " (plan: " + serviceState.servicePlan() + ").");
                    }
                    maybeBroadcastExpiryReminder();
                } catch (RuntimeException invalidSettings) {
                    diagnostic("settings-invalid", "API settings; invalid settings response; will retry", false);
                } finally {
                    settingsRefreshing.set(false);
                }
            });
        } catch (RuntimeException failure) {
            settingsRefreshing.set(false);
            diagnostic("settings-start", "API settings; could not start refresh; "
                    + failure.getClass().getSimpleName(), false);
        }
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
        long started = System.nanoTime();
        return HttpTransport.send(client, request)
                .thenApply(response -> {
                    int status = response.statusCode();
                    JsonObject json = status / 100 == 2
                            ? new JsonParser().parse(response.body()).getAsJsonObject() : null;
                    return new CaptureResult(status, json, abbreviate(response.body()));
                })
                .exceptionally(failure -> {
                    noteFailure(request, started, failure);
                    return new CaptureResult(0, null, failure.getClass().getSimpleName());
                });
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
        String endpoint = plugin.config().apiUrl();
        return new TrainingJobs(path -> builder(endpoint, path, key), request -> send(request, false)).train();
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

    public CompletableFuture<JsonObject> reportKick(String player, String uuid, double probability,
                                                     double buffer, String detail) {
        return events.reportKick(player, uuid, probability, buffer, detail);
    }

    public CompletableFuture<JsonObject> reportAlert(String player, String uuid, double probability,
                                                      double buffer, String detail, boolean notifyWebhook) {
        return events.reportAlert(player, uuid, probability, buffer, detail, notifyWebhook);
    }

    public CompletableFuture<JsonObject> reportPlayer(String player, String uuid, String detail, String by) {
        return events.reportPlayer(player, uuid, detail, by);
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
        if (!probeInFlight.compareAndSet(false, true)) return;
        try {
            HttpRequest request = builder("/ready", "").GET().build();
            long started = System.nanoTime();
            HttpTransport.send(client, request).whenComplete((response, failure) -> {
                try {
                    httpReachable = failure == null;
                    if (failure != null) {
                        noteFailure(request, started, failure);
                        recordInferenceAvailability(false);
                        return;
                    }
                    int status = response.statusCode();
                    if (status == 404 || (status == 200 && response.headers().firstValue("Content-Type")
                            .orElse("").startsWith("text/html"))) {
                        legacyReadiness = true;
                        recordInferenceAvailability(true);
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
                            diagnostic("ready-invalid", "API readiness; invalid JSON response", false);
                        }
                    }
                    recordInferenceAvailability(ready);
                    if (!ready) diagnostic("ready-failed", "API readiness; HTTP " + status
                            + "; ready=false; automatic probe every 5s", false);
                } finally {
                    probeInFlight.set(false);
                }
            });
        } catch (RuntimeException failure) {
            probeInFlight.set(false);
            recordInferenceAvailability(false);
            diagnostic("probe-start", "API readiness; could not start probe; "
                    + failure.getClass().getSimpleName(), false);
        }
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
        return send(request, votes, ignored -> {});
    }

    private CompletableFuture<JsonObject> send(HttpRequest request, boolean votes,
                                               java.util.function.Consumer<String> failureReason) {
        final String requestRoute = route(request);
        final boolean predictPath = requestRoute.startsWith("/predict");
        final PredictionCooldown cooldownState = predictPath
                ? predictionCooldowns.computeIfAbsent(requestRoute, ignored -> new PredictionCooldown()) : null;
        final boolean inference = votes && predictPath;
        if (predictPath) {
            var check = cooldownState.check(System.currentTimeMillis());
            if (check.remainingMs() > 0) {
                failureReason.accept("HTTP 429 cooldown, " + check.remainingMs() + " ms left");
                return CompletableFuture.completedFuture(null);
            }
            if (check.ended()) {
                diagnostic("cooldown-ended", "API " + requestRoute + "; cooldown ended; skipped windows="
                        + check.skipped(), true);
            }
        }
        long started = System.nanoTime();
        return HttpTransport.send(client, request)
                .thenApply(response -> {
                    if (predictPath && response.statusCode() / 100 == 2) {
                        recordPredictLatency((System.nanoTime() - started) / 1_000_000L);
                    }
                    if (response.statusCode() / 100 != 2) failureReason.accept("HTTP " + response.statusCode());
                    if (inference && !legacyReadiness && response.statusCode() >= 500) {
                        recordInferenceAvailability(false);
                    }
                    if (response.statusCode() == 429) {
                        long cooldown = retryAfterMs(response.headers().firstValue("Retry-After").orElse(""));
                        if (predictPath) cooldownState.extendUntil(System.currentTimeMillis() + cooldown);
                        diagnostic("rate-limit-" + requestRoute, "API " + route(request) + "; HTTP 429; retry after="
                                + cooldown + "ms; prediction cooldown=" + predictPath, false);
                        return null;
                    }
                    if (response.statusCode() == 409 && predictPath) {
                        diagnostic("model-changed", "API " + route(request)
                                + "; HTTP 409; refreshing model settings", false);
                        refreshSettings();
                        return null;
                    }
                    if (response.statusCode() == 422 && predictPath
                            && response.body() != null
                            && (response.body().contains("Ñ‚Ð¸Ðº") || response.body().contains("tick"))) {
                        serviceState.predictWantsTicks(Boolean.TRUE);
                    }
                    if (response.statusCode() / 100 != 2) {
                        diagnostic("http-" + route(request) + response.statusCode(), "API " + route(request)
                                + "; HTTP " + response.statusCode() + "; elapsed=" + elapsedMs(started) + "ms", false);
                        if (response.statusCode() == 403
                                && response.body() != null
                                && response.body().contains("\"001\"")) {
                            plugin.getLogger().warning("The service does not accept this key"
                                    + " from this address: the server address in the panel is not"
                                    + " the one this server connects from. /oai connect rebinds it.");
                        }
                        return null;
                    }
                    String body = response.body();
                    if (body == null || body.isBlank()) {
                        failureReason.accept("empty API response");
                        if (inference) diagnostic("empty", "API " + route(request) + "; empty prediction response", false);
                        return null;
                    }
                    var element = new JsonParser().parse(body);
                    if (!element.isJsonObject()) {
                        diagnostic("not-object", "API " + route(request) + "; expected JSON object", false);
                        return null;
                    }
                    JsonObject parsed = element.getAsJsonObject();
                    if (inference) {
                        if (!validProbability(parsed)) {
                            failureReason.accept("invalid probability");
                            diagnostic("invalid-probability", "API " + route(request)
                                    + "; missing or invalid probability; result discarded", false);
                            return null;
                        }
                        recordInferenceAvailability(true);
                    }
                    return parsed;
                })
                .exceptionally(throwable -> {
                    noteFailure(request, started, throwable);
                    Throwable cause = throwable instanceof java.util.concurrent.CompletionException && throwable.getCause() != null ? throwable.getCause() : throwable;
                    failureReason.accept(cause.getClass().getSimpleName());
                    if (inference && !legacyReadiness) recordInferenceAvailability(false);
                    return null;
                });
    }

    private void markReachable(boolean value) {
        if (reachable.getAndSet(value) == value) {
            return;
        }
        if (value) {
            diagnostic("recovered", "API recovered; analysis resumed", true);
        } else {
            diagnostic("paused", "API unavailable; analysis paused; automatic probe every 5s", true);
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

    static boolean validProbability(JsonObject response) {
        try {
            var value = response.get("probability");
            if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return false;
            double probability = value.getAsDouble();
            return Double.isFinite(probability) && probability >= 0.0 && probability <= 1.0;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    static long retryAfterMs(String value) {
        try {
            return Math.max(1L, Math.min(300L, Long.parseLong(value.trim()))) * 1000L;
        } catch (RuntimeException notSeconds) {
            try {
                long until = java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                        .toInstant().toEpochMilli();
                return Math.max(1000L, Math.min(300_000L, until - System.currentTimeMillis()));
            } catch (RuntimeException invalid) {
                return RATE_LIMIT_COOLDOWN_MS;
            }
        }
    }

    private static long elapsedMs(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private static String route(HttpRequest request) {
        // Dynamic paths (link tokens, job/session IDs) must never reach the diagnostics menu.
        String path = request.uri().getPath();
        if (path == null) return "other";
        for (String known : List.of("/predict/crystal", "/predict/hits", "/predict",
                "/ready", "/samples", "/plugin/settings", "/plugin/dataset-access", "/plugin/commands/claim")) {
            if (path.endsWith(known)) return known;
        }
        return "other";
    }

    private void noteFailure(HttpRequest request, long started, Throwable failure) {
        while ((failure instanceof java.util.concurrent.CompletionException
                || failure instanceof java.util.concurrent.ExecutionException) && failure.getCause() != null) {
            failure = failure.getCause();
        }
        boolean timeout = failure instanceof java.net.http.HttpTimeoutException
                || failure instanceof java.util.concurrent.TimeoutException;
        failures.incrementAndGet();
        if (timeout) timeouts.incrementAndGet();
        diagnostic("failure-" + route(request) + "-" + timeout,
                "API " + route(request) + "; " + (timeout ? "TIMEOUT" : failure.getClass().getSimpleName())
                        + "; elapsed=" + elapsedMs(started) + "ms; timeout="
                        + request.timeout().orElse(Duration.ZERO).toMillis() + "ms; failures=" + failures.get()
                        + "; timeouts=" + timeouts.get(), false);
    }

    private void diagnostic(String key, String message, boolean transition) {
        long now = System.currentTimeMillis();
        java.util.concurrent.atomic.AtomicBoolean emit = new java.util.concurrent.atomic.AtomicBoolean();
        diagnosticTimes.compute(key, (ignored, last) -> {
            if (transition || last == null || now - last >= 30_000L) {
                emit.set(true);
                return now;
            }
            return last;
        });
        if (emit.get()) {
            ApiDiagnostic record = new ApiDiagnostic(
                    key.equals("recovered") || key.equals("cooldown-ended")
                            ? java.util.logging.Level.INFO : java.util.logging.Level.WARNING, message);
            record.setLoggerName(plugin.getLogger().getName());
            plugin.getLogger().log(record);
        }
    }
}
