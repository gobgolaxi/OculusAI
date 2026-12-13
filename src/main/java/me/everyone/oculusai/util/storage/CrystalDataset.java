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
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.detection.crystal.CrystalSchema;
import me.everyone.oculusai.util.network.UploadQueue;
import me.everyone.oculusai.util.player.PlayerData;

public final class CrystalDataset implements Service {

    public record Entry(UUID uuid, String name, String label) {
    }

    private final OculusAI plugin;
    private final Map<UUID, Entry> roster = new ConcurrentHashMap<>();
    private volatile boolean collecting;
    private volatile long collectingSinceMs;

    public CrystalDataset(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void disable() {
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data != null) {
                data.crystal().recording(false);
            }
        }
        collecting = false;
    }

    public void enrol(PlayerData data, String label) {
        roster.put(data.uuid(), new Entry(data.uuid(), data.name(), label));
        if (collecting) {
            data.crystal().recording(true);
        }
    }

    public boolean unenrol(UUID uuid) {
        Entry removed = roster.remove(uuid);
        PlayerData data = plugin.data().get(uuid);
        if (data != null) {
            data.crystal().recording(false);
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

    public Entry entry(UUID uuid) {
        return roster.get(uuid);
    }

    public boolean collecting() {
        return collecting;
    }

    public long collectingSinceMs() {
        return collectingSinceMs;
    }

    public int totalRecorded() {
        return roster.keySet().stream().mapToInt(uuid -> Math.max(0, recorded(uuid))).sum();
    }

    public int recorded(UUID uuid) {
        PlayerData data = plugin.data().get(uuid);
        return data == null ? -1 : data.crystal().recorded();
    }

    public int start() {
        if (!collecting) {
            collectingSinceMs = System.currentTimeMillis();
        }
        collecting = true;
        int started = 0;
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data != null) {
                data.crystal().recording(true);
                started++;
            }
        }
        return started;
    }

    public boolean serviceAccepts() {
        if (!plugin.api().datasetAccess()) return true;
        Set<Integer> offered = plugin.api().serviceSchemas();
        return offered.isEmpty() || offered.contains(CrystalSchema.VERSION);
    }

    public Map<String, CompletableFuture<Integer>> stop() {
        collecting = false;
        Map<String, CompletableFuture<Integer>> results = new LinkedHashMap<>();
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data == null) {
                continue;
            }
            data.crystal().recording(false);
            List<List<double[]>> drained = data.crystal().drain();
            List<double[]> rows = drained.get(0);
            List<double[]> ticks = drained.get(1);
            if (rows.isEmpty()) {
                continue;
            }
            UploadQueue.Batch batch = new UploadQueue.Batch(entry.label(), entry.name(),
                    entry.uuid().toString(), CrystalSchema.COLUMNS, rows, true, "manual",
                    entry.uuid().toString(), List.of(), CrystalSchema.VERSION,
                    ticks, CrystalSchema.TICK_CHANNELS);
            results.put(entry.name(), plugin.uploads().submit(batch));
        }
        return results;
    }
}
