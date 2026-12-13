package me.everyone.oculusai.util.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.lang.reflect.Type;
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
    private static final Type LIST_TYPE = new TypeToken<List<NoteEntry>>() {}.getType();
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
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("mod-notes.json");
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
                target,
                targetUuid == null ? "" : targetUuid,
                author,
                text.trim(),
                System.currentTimeMillis(),
                score,
                buffer,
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
            List<NoteEntry> loaded = GSON.fromJson(raw, LIST_TYPE);
            if (loaded != null) {
                notes.addAll(loaded);
            }
        } catch (Exception failure) {
            plugin.getLogger().log(Level.WARNING, "Failed to load mod-notes.json", failure);
        }
    }

    private synchronized void save() {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(notes, LIST_TYPE), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFallback) {
            try {
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, GSON.toJson(notes, LIST_TYPE), StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException failure) {
                plugin.getLogger().log(Level.WARNING, "Failed to save mod-notes.json", failure);
            }
        }
    }
}
