package me.everyone.oculusai.network;

import me.everyone.oculusai.core.Service;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;

public final class UploadQueue implements Service {

    public static final String LOCAL_FOLDER = "datasets";
    public static final int RETRY_SECONDS = 5;

    private static final int MAX_BATCHES = 64;

    public record Batch(String label, String player, String uuid,
                        List<String> featureNames, List<double[]> rows,
                        boolean enabled, String source, String person,
                        List<double[]> context, int featureVersion,
                        List<double[]> ticks, List<String> tickChannels, UUID captureId,
                        String subtype) {

        public Batch(String label, String player, String uuid,
                     List<String> featureNames, List<double[]> rows,
                     boolean enabled, String source, String person,
                     List<double[]> context, int featureVersion,
                     List<double[]> ticks, List<String> tickChannels, UUID captureId) {
            this(label, player, uuid, featureNames, rows, enabled, source, person,
                    context, featureVersion, ticks, tickChannels, captureId, "");
        }

        public Batch(String label, String player, String uuid,
                     List<String> featureNames, List<double[]> rows,
                     boolean enabled, String source, String person,
                     List<double[]> context, int featureVersion,
                     List<double[]> ticks, List<String> tickChannels) {
            this(label, player, uuid, featureNames, rows, enabled, source, person,
                    context, featureVersion, ticks, tickChannels, UUID.randomUUID(), "");
        }

        public Batch(String label, String player, String uuid,
                     List<String> featureNames, List<double[]> rows,
                     boolean enabled, String source, String person,
                     List<double[]> context, int featureVersion) {
            this(label, player, uuid, featureNames, rows, enabled, source, person,
                    context, featureVersion, List.of(), List.of());
        }
    }

    private record Held(Batch batch, Path file) {
    }

    private final OculusAI plugin;
    private final Deque<Held> pending = new ArrayDeque<>();
    private final AtomicBoolean sending = new AtomicBoolean();
    private ScheduledFuture<?> task;

    public UploadQueue(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        restore();
        long period = RETRY_SECONDS * 1000L;
        task = plugin.worker().repeat(this::flush, period, period, TimeUnit.MILLISECONDS);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel(false);
            task = null;
        }
        int lost = size();
        if (lost > 0) {
            plugin.getLogger().warning("Shutting down with " + lost
                    + " capture(s) still unsent; they are kept on disk and will be sent"
                    + " after the restart");
        }
    }

    private Path folder() {
        Path folder = plugin.getDataFolder().toPath().resolve("unsent");
        try {
            Files.createDirectories(folder);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not create the folder for unsent captures", failure);
        }
        return folder;
    }

    public CompletableFuture<Integer> submit(Batch batch) {
        if (batch.rows().isEmpty()) {
            return CompletableFuture.completedFuture(0);
        }
        if (!plugin.api().datasetAccess()) {
            return CompletableFuture.supplyAsync(() -> saveLocal(batch), plugin.worker().executor());
        }
        return CompletableFuture.supplyAsync(() -> write(batch), plugin.worker().executor())
                .thenCompose(file -> plugin.api().addSamples(batch).thenApply(result -> {
                    if (result.confirms(batch.captureId())) {
                        delete(file);
                        return result.response().has("stored")
                                ? result.response().get("stored").getAsInt() : batch.rows().size();
                    }
                    if (result.status() == 401 || result.status() == 403) {
                        Integer saved = saveLocal(batch);
                        if (saved != null) {
                            delete(file);
                            return saved;
                        }
                    }
                    if (!result.rejected() || !archive(file, "HTTP " + result.status() + ": " + result.detail())) {
                        offer(batch, file);
                    }
                    return null;
                }));
    }

    private void offer(Batch batch, Path file) {
        if (batch.rows().isEmpty()) {
            return;
        }
        int waiting;
        boolean dropped = false;
        synchronized (pending) {
            if (pending.size() >= MAX_BATCHES) {
                Held oldest = pending.pollFirst();
                dropped = true;
                if (oldest != null) {
                    archive(oldest.file(), "retry queue capacity reached");
                }
            }
            pending.addLast(new Held(batch, file));
            waiting = pending.size();
        }
        if (dropped) {
            plugin.getLogger().severe("Unsent captures hit the limit of " + MAX_BATCHES
                    + "; the oldest was moved out of the retry queue. The service has been unreachable"
                    + " for a long time - check that api.url is reachable");
        }
        plugin.getLogger().warning("Capture for " + batch.player() + " (" + batch.rows().size()
                + " windows) was not accepted; retrying every " + RETRY_SECONDS
                + "s, " + waiting + " waiting");
    }

    private boolean archive(Path file, String reason) {
        if (file == null) {
            return false;
        }
        try {
            Path rejected = Files.createDirectories(folder().resolve("rejected"));
            Path destination = rejected.resolve(file.getFileName());
            Files.move(file, destination);
            try {
                Files.writeString(destination.resolveSibling(destination.getFileName() + ".reason.txt"), reason);
            } catch (IOException failure) {
                plugin.getLogger().log(Level.WARNING, "Could not save capture rejection reason", failure);
            }
            plugin.getLogger().warning("Capture " + destination.getFileName()
                    + " moved to rejected: " + reason);
            return true;
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Could not archive rejected capture", failure);
            return false;
        }
    }

    public int size() {
        synchronized (pending) {
            return pending.size();
        }
    }

    public int windows() {
        synchronized (pending) {
            return pending.stream().mapToInt(held -> held.batch().rows().size()).sum();
        }
    }

    public void flush() {
        if (!plugin.api().datasetAccess() || !sending.compareAndSet(false, true)) {
            return;
        }
        Held held;
        synchronized (pending) {
            held = pending.peekFirst();
        }
        if (held == null) {
            sending.set(false);
            return;
        }
        Batch batch = held.batch();

        plugin.api().addSamples(batch)
                .whenComplete((result, failure) -> {
                    try {
                        if (result != null && (result.status() == 401 || result.status() == 403)) {
                            saveLocal(batch);
                            synchronized (pending) {
                                pending.remove(held);
                            }
                            delete(held.file());
                            plugin.getLogger().warning("Held capture for " + batch.player()
                                    + " refused (HTTP " + result.status() + "); saved locally.");
                            return;
                        }
                        if (result == null || (!result.confirms(batch.captureId())
                                && !(result.rejected() && archive(held.file(),
                                "HTTP " + result.status() + ": " + result.detail())))) {
                            return;
                        }
                        int left;
                        synchronized (pending) {
                            pending.remove(held);
                            left = pending.size();
                        }
                        if (result.rejected()) {
                            return;
                        }
                        delete(held.file());
                        plugin.getLogger().info("Held capture for " + batch.player()
                                + " (" + batch.rows().size() + " windows) went through"
                                + (left == 0 ? "" : "; " + left + " still waiting"));
                    } catch (RuntimeException error) {
                        plugin.getLogger().log(Level.WARNING,
                                "Error finishing a held capture", error);
                    } finally {
                        sending.set(false);
                    }
                });
    }

    private Integer saveLocal(Batch batch) {
        try {
            writeCapture(plugin.getDataFolder().toPath().resolve(LOCAL_FOLDER), batch,
                         CapturePayload.encode(batch));
            return batch.rows().size();
        } catch (IOException | RuntimeException failure) {
            plugin.getLogger().log(Level.SEVERE, "Could not save local dataset for " + batch.player(), failure);
            return null;
        }
    }

    private Path write(Batch batch) {
        JsonObject json = new JsonObject();
        json.addProperty("capture_id", batch.captureId().toString());
        json.addProperty("label", batch.label());
        json.addProperty("player", batch.player());
        json.addProperty("uuid", batch.uuid());
        json.addProperty("enabled", batch.enabled());
        json.addProperty("source", batch.source());
        json.addProperty("person", batch.person());
        json.addProperty("subtype", batch.subtype());
        json.addProperty("feature_version", batch.featureVersion());
        JsonArray names = new JsonArray();
        batch.featureNames().forEach(names::add);
        json.add("feature_names", names);
        json.add("samples", numbers(batch.rows()));
        if (batch.context() != null && batch.context().size() == batch.rows().size()) {
            json.add("context", numbers(batch.context()));
        }
        if (batch.ticks() != null && batch.ticks().size() == batch.rows().size()) {
            json.add("ticks", numbers(batch.ticks()));
            JsonArray channels = new JsonArray();
            batch.tickChannels().forEach(channels::add);
            json.add("tick_channels", channels);
        }
        try {
            return writeCapture(folder(), batch, json);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.SEVERE, "Could not save an unsent capture to disk", failure);
            return null;
        }
    }

    static Path writeCapture(Path folder, Batch batch, JsonObject payload) throws IOException {
        Files.createDirectories(folder);
        String stamp = java.time.LocalDateTime.now().toString().replace(':', '-');
        Path file = folder.resolve(stamp + "-" + safe(batch.player()) + "-" + batch.captureId() + ".json");
        Path temporary = Files.createTempFile(folder, ".capture-", ".tmp");
        try {
            Files.writeString(temporary, payload.toString(), StandardCharsets.UTF_8);
            return Files.move(temporary, file);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private void restore() {
        Path folder = folder();
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, "*.json")) {
            for (Path path : stream) {
                files.add(path);
            }
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not read the folder of unsent captures", failure);
            return;
        }
        files.sort(Path::compareTo);
        int restored = 0;
        for (Path path : files) {
            Batch batch = read(path);
            if (batch == null) {
                continue;
            }
            synchronized (pending) {
                pending.addLast(new Held(batch, path));
            }
            restored++;
        }
        if (restored > 0) {
            plugin.getLogger().info("Restored " + restored
                    + " unsent capture(s) from disk; they will be sent again");
        }
    }

    private Batch read(Path path) {
        try {
            JsonObject json = new JsonParser()
                    .parse(Files.readString(path, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            List<String> names = new ArrayList<>();
            for (var element : json.getAsJsonArray("feature_names")) {
                names.add(element.getAsString());
            }
            List<double[]> rows = doubles(json.getAsJsonArray("samples"));
            List<double[]> context = json.has("context")
                    ? doubles(json.getAsJsonArray("context")) : List.of();
            List<double[]> ticks = json.has("ticks")
                    ? doubles(json.getAsJsonArray("ticks")) : List.of();
            List<String> channels = new ArrayList<>();
            if (json.has("tick_channels")) {
                for (var element : json.getAsJsonArray("tick_channels")) {
                    channels.add(element.getAsString());
                }
            }
            return new Batch(json.get("label").getAsString(),
                    json.get("player").getAsString(),
                    json.has("uuid") ? json.get("uuid").getAsString() : "",
                    names, rows,
                    !json.has("enabled") || json.get("enabled").getAsBoolean(),
                    json.has("source") ? json.get("source").getAsString() : "manual",
                    json.has("person") ? json.get("person").getAsString() : "",
                    context,
                    json.has("feature_version") ? json.get("feature_version").getAsInt() : 5,
                    ticks, channels, json.has("capture_id")
                    ? UUID.fromString(json.get("capture_id").getAsString())
                    : UUID.nameUUIDFromBytes(path.getFileName().toString().getBytes(StandardCharsets.UTF_8)),
                    json.has("subtype") && !json.get("subtype").isJsonNull()
                    ? json.get("subtype").getAsString() : "");
        } catch (Exception failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not read an unsent capture: " + path.getFileName(), failure);
            return null;
        }
    }

    private static List<double[]> doubles(JsonArray array) {
        List<double[]> rows = new ArrayList<>(array.size());
        for (var element : array) {
            JsonArray values = element.getAsJsonArray();
            double[] row = new double[values.size()];
            for (int i = 0; i < row.length; i++) {
                row[i] = values.get(i).isJsonNull() ? Double.NaN : values.get(i).getAsDouble();
            }
            rows.add(row);
        }
        return rows;
    }

    private static JsonArray numbers(List<double[]> rows) {
        JsonArray array = new JsonArray();
        for (double[] row : rows) {
            JsonArray values = new JsonArray();
            for (double value : row) {
                if (Double.isNaN(value)) {
                    values.add((Number) null);
                } else {
                    values.add(value);
                }
            }
            array.add(values);
        }
        return array;
    }

    private static String safe(String value) {
        return (value == null ? "unknown" : value).replaceAll("[^A-Za-z0-9_-]", "_");
    }

    private void delete(Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not delete a sent capture: " + file.getFileName(), failure);
        }
    }
}
