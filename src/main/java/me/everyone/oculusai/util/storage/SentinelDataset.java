package me.everyone.oculusai.util.storage;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.detection.sentinel.SentinelSchema;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.network.UploadQueue;
import me.everyone.oculusai.util.player.PlayerData;

public final class SentinelDataset implements Service {

    public record Entry(UUID uuid, String name, String label) {
    }

    private final OculusAI plugin;
    private final Map<UUID, Entry> roster = new ConcurrentHashMap<>();
    private volatile boolean collecting;

    public SentinelDataset(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void disable() {
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data != null) {
                data.sentinel().recording(false);
            }
        }
        collecting = false;
    }

    public void enrol(PlayerData data, String label) {
        roster.put(data.uuid(), new Entry(data.uuid(), data.name(), label));
        if (collecting) {
            data.sentinel().recording(true);
        }
    }

    public boolean unenrol(UUID uuid) {
        Entry removed = roster.remove(uuid);
        PlayerData data = plugin.data().get(uuid);
        if (data != null) {
            data.sentinel().recording(false);
        }
        return removed != null;
    }

    public Entry byName(String name) {
        for (Entry entry : roster.values()) {
            if (entry.name().equalsIgnoreCase(name)) {
                return entry;
            }
        }
        return null;
    }

    public Collection<Entry> roster() {
        return roster.values();
    }

    public boolean collecting() {
        return collecting;
    }

    public int recorded(UUID uuid) {
        PlayerData data = plugin.data().get(uuid);
        return data == null ? -1 : data.sentinel().recordedCount();
    }

    public int start() {
        collecting = true;
        int started = 0;
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data != null) {
                data.sentinel().recording(true);
                started++;
            }
        }
        return started;
    }

    public boolean serviceAccepts() {
        Set<Integer> offered = plugin.api().serviceSchemas();
        return offered.isEmpty() || offered.contains(SentinelSchema.VERSION);
    }

    public Map<String, CompletableFuture<Integer>> stop() {
        collecting = false;
        Map<String, CompletableFuture<Integer>> results = new LinkedHashMap<>();
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data == null) {
                continue;
            }
            data.sentinel().recording(false);
            List<double[]> rows = data.sentinel().drainRecorded();
            if (rows.isEmpty()) {
                continue;
            }
            UploadQueue.Batch batch = new UploadQueue.Batch(
                    entry.label(),
                    entry.name(),
                    entry.uuid().toString(),
                    SentinelSchema.COLUMNS,
                    rows,
                    true,
                    "manual",
                    entry.uuid().toString(),
                    List.of(),
                    SentinelSchema.VERSION
            );
            results.put(entry.name(), plugin.uploads().submit(batch));
        }
        return results;
    }
}
