package me.everyone.oculusai.util.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Service;

public final class ModNotesStore implements Service {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final int MAX_NOTES = 2000;

    public record NoteEntry(
            String id,
            String target,
            String targetUuid,
            String author,
            String text,
            long createdAt,
            double score,
            double buffer,
            String sentinel
    ) {}

    private final OculusAI plugin;
    private final Path file;
    private final List<NoteEntry> notes = new ArrayList<>();

    public ModNotesStore(OculusAI plugin) {
        this(plugin, plugin.getDataFolder().toPath().resolve("mod-notes.json"));
    }

    ModNotesStore(OculusAI plugin, Path file) {
        this.plugin = plugin;
        this.file = file;
    }

    @Override
    public void enable() {
        load();
    }

    @Override
    public void disable() {
        save();
    }

    public synchronized NoteEntry add(String target, String targetUuid, String author, String text,
                                      double score, double buffer, String sentinel) {
        String id = UUID.randomUUID().toString().substring(0, 8);
        NoteEntry entry = new NoteEntry(
                id,
                target == null ? "" : target,
                targetUuid == null ? "" : targetUuid,
                author == null ? "CONSOLE" : author,
                text == null ? "" : text.trim(),
                System.currentTimeMillis(),
                Double.isFinite(score) ? score : 0.0D,
                Double.isFinite(buffer) ? buffer : 0.0D,
                sentinel == null ? "" : sentinel
        );
        notes.add(0, entry);
        while (notes.size() > MAX_NOTES) {
            notes.remove(notes.size() - 1);
        }
        save();
        return entry;
    }

    public synchronized List<NoteEntry> listAll(int limit) {
        int count = Math.min(Math.max(1, limit), notes.size());
        return List.copyOf(notes.subList(0, count));
    }

    public synchronized List<NoteEntry> forTarget(String nameOrUuid, int limit) {
        if (nameOrUuid == null || nameOrUuid.isBlank()) {
            return listAll(limit);
        }
        String needle = nameOrUuid.trim().toLowerCase(Locale.ROOT);
        List<NoteEntry> matched = new ArrayList<>();
        for (NoteEntry entry : notes) {
            if ((entry.target() != null && entry.target().equalsIgnoreCase(needle))
                    || (entry.targetUuid() != null && entry.targetUuid().equalsIgnoreCase(needle))) {
                matched.add(entry);
                if (matched.size() >= limit) {
                    break;
                }
            }
        }
        return Collections.unmodifiableList(matched);
    }

    public synchronized int clearTarget(String nameOrUuid) {
        if (nameOrUuid == null || nameOrUuid.isBlank()) {
            return 0;
        }
        String needle = nameOrUuid.trim().toLowerCase(Locale.ROOT);
        int before = notes.size();
        notes.removeIf(entry ->
                (entry.target() != null && entry.target().equalsIgnoreCase(needle))
                        || (entry.targetUuid() != null && entry.targetUuid().equalsIgnoreCase(needle)));
        int removed = before - notes.size();
        if (removed > 0) {
            save();
        }
        return removed;
    }

    public synchronized int count() {
        return notes.size();
    }

    private synchronized void load() {
        notes.clear();
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String raw = Files.readString(file, StandardCharsets.UTF_8);
            if (raw.isBlank()) {
                return;
            }
            JsonElement parsed = GSON.fromJson(raw, JsonElement.class);
            if (parsed == null || !parsed.isJsonArray()) {
                return;
            }
            for (JsonElement el : parsed.getAsJsonArray()) {
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject obj = el.getAsJsonObject();
                notes.add(new NoteEntry(
                        str(obj, "id"),
                        str(obj, "target"),
                        str(obj, "targetUuid"),
                        str(obj, "author"),
                        str(obj, "text"),
                        lng(obj, "createdAt"),
                        dbl(obj, "score"),
                        dbl(obj, "buffer"),
                        str(obj, "sentinel")
                ));
            }
        } catch (Exception failure) {
            if (plugin != null) {
                plugin.getLogger().log(Level.WARNING, "Failed to load mod-notes.json", failure);
            }
        }
    }

    private synchronized void save() {
        JsonArray arr = new JsonArray();
        for (NoteEntry e : notes) {
            JsonObject obj = new JsonObject();
            obj.addProperty("id", e.id());
            obj.addProperty("target", e.target());
            obj.addProperty("targetUuid", e.targetUuid());
            obj.addProperty("author", e.author());
            obj.addProperty("text", e.text());
            obj.addProperty("createdAt", e.createdAt());
            obj.addProperty("score", Double.isFinite(e.score()) ? e.score() : 0.0D);
            obj.addProperty("buffer", Double.isFinite(e.buffer()) ? e.buffer() : 0.0D);
            obj.addProperty("sentinel", e.sentinel());
            arr.add(obj);
        }
        String json = GSON.toJson(arr);
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFallback) {
            try {
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, json, StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException failure) {
                if (plugin != null) {
                    plugin.getLogger().log(Level.WARNING, "Failed to save mod-notes.json", failure);
                }
            }
        }
    }

    private static String str(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return el != null && !el.isJsonNull() ? el.getAsString() : "";
    }

    private static long lng(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull()) return 0L;
        try {
            return el.getAsLong();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static double dbl(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || el.isJsonNull()) return 0.0D;
        try {
            double v = el.getAsDouble();
            return Double.isFinite(v) ? v : 0.0D;
        } catch (Exception ignored) {
            return 0.0D;
        }
    }
}
