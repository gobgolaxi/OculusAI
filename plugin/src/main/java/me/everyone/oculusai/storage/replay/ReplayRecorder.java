package me.everyone.oculusai.storage.replay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Platform;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.World;
import org.bukkit.entity.Player;

public final class ReplayRecorder implements Service {

    private static final int MAX_ACTORS = 24;
    private static final int FORMAT_VERSION = 1;

    private final OculusAI plugin;
    private final Map<UUID, Deque<ReplayFrame>> buffers = new ConcurrentHashMap<>();
    private final Map<UUID, ConcurrentLinkedQueue<ReplayFrame.Hit>> pending =
            new ConcurrentHashMap<>();
    private final Map<UUID, Integer> ticks = new ConcurrentHashMap<>();
    private final Map<UUID, Platform.Cancellable> followers = new ConcurrentHashMap<>();
    private TickLoop.Handle task;
    private ReplayListener listener;

    public ReplayRecorder(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        if (!plugin.config().replayEnabled()) {
            return;
        }
        if (listener == null) {
            listener = new ReplayListener(plugin);
            plugin.getServer().getPluginManager().registerEvents(listener, plugin);
        }
        if (plugin.platform().folia()) {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                follow(player);
            }
            return;
        }
        task = plugin.ticks().every(1L, this::sampleAll);
    }

    @Override
    public void disable() {
        if (listener != null) {
            org.bukkit.event.HandlerList.unregisterAll(listener);
            listener = null;
        }
        if (task != null) {
            task.cancel();
            task = null;
        }
        followers.values().forEach(Platform.Cancellable::cancel);
        followers.clear();
        buffers.clear();
        pending.clear();
        ticks.clear();
    }

    @Override
    public void reload() {
        disable();
        enable();
    }

    public void follow(Player player) {
        if (!plugin.config().replayEnabled() || !plugin.platform().folia() || player == null) {
            return;
        }
        Platform.Cancellable existing = followers.remove(player.getUniqueId());
        if (existing != null) {
            existing.cancel();
        }
        followers.put(player.getUniqueId(),
                plugin.platform().entityRepeating(player, 1L, 1L, () -> sample(player)));
    }

    public void unfollow(Player player) {
        if (player == null) {
            return;
        }
        Platform.Cancellable existing = followers.remove(player.getUniqueId());
        if (existing != null) {
            existing.cancel();
        }
    }

    public void forget(UUID uuid) {
        buffers.remove(uuid);
        pending.remove(uuid);
        ticks.remove(uuid);
    }

    void note(UUID suspect, ReplayFrame.Hit hit) {
        if (!plugin.config().replayEnabled() || !buffers.containsKey(suspect)) {
            return;
        }
        pending.computeIfAbsent(suspect, id -> new ConcurrentLinkedQueue<>()).add(hit);
    }

    private void sampleAll() {
        long now = System.currentTimeMillis();
        long combatMs = plugin.config().replayCombatMs();
        int frames = Math.max(20, plugin.config().replaySeconds() * 20);
        for (PlayerData data : plugin.data().all()) {
            sample(data, now, combatMs, frames);
        }
    }

    private void sample(Player player) {
        PlayerData data = plugin.data().get(player);
        if (data != null) {
            sample(data, System.currentTimeMillis(), plugin.config().replayCombatMs(),
                    Math.max(20, plugin.config().replaySeconds() * 20));
        }
    }

    private void sample(PlayerData data, long now, long combatMs, int frames) {
        Player player = data.player();
        if (player == null || !player.isOnline()) {
            return;
        }
        UUID uuid = data.uuid();
        if (!data.inCombat(now, combatMs)) {
            if (buffers.remove(uuid) != null) {
                pending.remove(uuid);
                ticks.remove(uuid);
            }
            return;
        }
        if (plugin.bypass().isBypassed(player)) {
            return;
        }

        Deque<ReplayFrame> buffer = buffers.computeIfAbsent(uuid, id -> new ArrayDeque<>());
        int tick = ticks.merge(uuid, 1, Integer::sum);

        Location where = player.getLocation();
        int flags = 0;
        if (player.isSprinting()) flags |= ReplayFrame.FLAG_SPRINTING;
        if (player.isSneaking()) flags |= ReplayFrame.FLAG_SNEAKING;
        if (player.isOnGround()) flags |= ReplayFrame.FLAG_ON_GROUND;
        if (where.getBlock().isLiquid()) flags |= ReplayFrame.FLAG_IN_WATER;

        ReplayFrame frame = new ReplayFrame(tick,
                where.getX(), where.getY(), where.getZ(),
                where.getYaw(), where.getPitch(), flags,
                data.probability(), data.buffer(),
                actors(player), drain(uuid));

        synchronized (buffer) {
            buffer.addLast(frame);
            while (buffer.size() > frames) {
                buffer.removeFirst();
            }
        }
    }

    private List<ReplayFrame.Hit> drain(UUID uuid) {
        ConcurrentLinkedQueue<ReplayFrame.Hit> queue = pending.get(uuid);
        if (queue == null || queue.isEmpty()) {
            return List.of();
        }
        List<ReplayFrame.Hit> hits = new ArrayList<>(2);
        ReplayFrame.Hit hit;
        while ((hit = queue.poll()) != null) {
            hits.add(hit);
        }
        return List.copyOf(hits);
    }

    private List<ReplayFrame.Actor> actors(Player player) {
        double radius = plugin.config().replayRadius();
        List<ReplayFrame.Actor> actors = new ArrayList<>();
        Location at = new Location(null, 0, 0, 0);
        try {
            for (Entity entity : player.getNearbyEntities(radius, radius, radius)) {
                if (actors.size() >= MAX_ACTORS) {
                    break;
                }
                entity.getLocation(at);
                double health = entity instanceof LivingEntity living ? living.getHealth() : 0.0D;
                actors.add(new ReplayFrame.Actor(entity.getEntityId(),
                        types.index(entity.getType().name()),
                        at.getX(), at.getY(), at.getZ(),
                        at.getYaw(), at.getPitch(), health));
            }
        } catch (RuntimeException crossRegion) {
            return List.of();
        }
        return List.copyOf(actors);
    }

    private final TypeTable types = new TypeTable();

    private static final class TypeTable {

        private final Map<String, Integer> indices = new LinkedHashMap<>();

        synchronized int index(String name) {
            Integer known = indices.get(name);
            if (known != null) {
                return known;
            }
            int next = indices.size();
            indices.put(name, next);
            return next;
        }

        synchronized JsonArray toJson() {
            JsonArray array = new JsonArray();
            indices.keySet().forEach(array::add);
            return array;
        }
    }

    public void capture(PlayerData data, String kind) {
        if (!plugin.config().replayEnabled()) {
            return;
        }
        Player player = data.player();
        if (player == null || !player.isOnline()) {
            return;
        }
        Deque<ReplayFrame> buffer = buffers.get(data.uuid());
        if (buffer == null) {
            return;
        }
        List<ReplayFrame> frozen;
        synchronized (buffer) {
            if (buffer.isEmpty()) {
                return;
            }
            frozen = List.copyOf(buffer);
        }

        plugin.platform().onEntity(player, () -> {
            JsonObject payload = build(data, player, kind, frozen);
            if (payload == null) {
                return;
            }
            plugin.api().uploadReplay(payload).thenAccept(answer -> {
                if (answer == null) {
                    plugin.getLogger().warning("Replay for " + data.name()
                            + " was not accepted by the service");
                    return;
                }
                String id = answer.has("id") ? answer.get("id").getAsString() : "";
                plugin.getLogger().info("Replay of " + data.name() + " stored as " + id);
            });
        });
    }

    private JsonObject build(PlayerData data, Player player, String kind,
                             List<ReplayFrame> frames) {
        JsonObject out = new JsonObject();
        out.addProperty("format", FORMAT_VERSION);
        out.addProperty("player", data.name());
        out.addProperty("uuid", data.uuid().toString());
        out.addProperty("kind", kind);
        out.addProperty("probability", round(data.probability(), 4));
        out.addProperty("buffer", round(data.buffer(), 3));
        out.addProperty("at", System.currentTimeMillis());
        out.addProperty("world", player.getWorld().getName());
        out.addProperty("radius", plugin.config().replayRadius());
        out.addProperty("self_id", player.getEntityId());

        try {
            List<double[]> path = new ArrayList<>(frames.size());
            for (ReplayFrame frame : frames) {
                path.add(new double[]{frame.x(), frame.y(), frame.z()});
            }
            path.add(new double[]{player.getLocation().getX(),
                    player.getLocation().getY(), player.getLocation().getZ()});
            World world = player.getWorld();
            SceneCapture.ChunkFilter readable = plugin.platform().folia()
                    ? (chunkX, chunkZ) -> plugin.platform().owns(world, chunkX, chunkZ)
                    : null;
            JsonObject terrain = SceneCapture.terrain(world, path,
                    plugin.config().replayRadius(), readable);
            if (terrain != null) {
                out.add("terrain", terrain);
            }
        } catch (RuntimeException unreadable) {
            plugin.getLogger().fine("Replay terrain for " + data.name()
                    + " could not be read: " + unreadable.getMessage());
        }

        JsonArray rows = new JsonArray();
        for (ReplayFrame frame : frames) {
            rows.add(frameJson(frame));
        }
        out.add("frames", rows);
        out.add("types", types.toJson());
        out.add("names", names(player, frames));

        int limit = plugin.config().replayMaxKb() * 1024;
        String encoded = out.toString();
        if (encoded.length() <= limit) {
            return out;
        }
        out.remove("terrain");
        while (out.toString().length() > limit && rows.size() > 20) {
            rows.remove(0);
        }
        if (out.toString().length() > limit) {
            plugin.getLogger().warning("Replay of " + data.name()
                    + " is over " + plugin.config().replayMaxKb() + " KB even trimmed; dropped");
            return null;
        }
        return out;
    }

    private JsonObject frameJson(ReplayFrame frame) {
        JsonObject out = new JsonObject();
        out.addProperty("t", frame.tick());
        JsonArray self = new JsonArray();
        self.add(round(frame.x(), 3));
        self.add(round(frame.y(), 3));
        self.add(round(frame.z(), 3));
        self.add(round(frame.yaw(), 2));
        self.add(round(frame.pitch(), 2));
        self.add(frame.flags());
        out.add("s", self);
        out.addProperty("p", round(frame.probability(), 4));
        out.addProperty("b", round(frame.buffer(), 3));

        if (!frame.actors().isEmpty()) {
            JsonArray actors = new JsonArray();
            for (ReplayFrame.Actor actor : frame.actors()) {
                JsonArray row = new JsonArray();
                row.add(actor.id());
                row.add(actor.type());
                row.add(round(actor.x(), 3));
                row.add(round(actor.y(), 3));
                row.add(round(actor.z(), 3));
                row.add(round(actor.yaw(), 2));
                row.add(round(actor.pitch(), 2));
                row.add(round(actor.health(), 1));
                actors.add(row);
            }
            out.add("a", actors);
        }

        if (!frame.hits().isEmpty()) {
            JsonArray hits = new JsonArray();
            for (ReplayFrame.Hit hit : frame.hits()) {
                JsonArray row = new JsonArray();
                row.add(hit.attacker());
                row.add(hit.victim());
                row.add(hit.crit() ? 1 : 0);
                row.add(round(hit.damage(), 2));
                hits.add(row);
            }
            out.add("h", hits);
        }
        return out;
    }

    private JsonObject names(Player suspect, List<ReplayFrame> frames) {
        JsonObject out = new JsonObject();
        out.addProperty(Integer.toString(suspect.getEntityId()), suspect.getName());
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (ReplayFrame frame : frames) {
            for (ReplayFrame.Actor actor : frame.actors()) {
                if (!seen.add(actor.id())) {
                    continue;
                }
                Player named = playerById(actor.id());
                if (named != null) {
                    out.addProperty(Integer.toString(actor.id()), named.getName());
                }
            }
        }
        return out;
    }

    private Player playerById(int entityId) {
        for (PlayerData data : plugin.data().all()) {
            if (data.entityId() == entityId) {
                return data.player();
            }
        }
        return null;
    }

    private static double round(double value, int places) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 0.0D;
        }
        double factor = Math.pow(10, places);
        return Math.round(value * factor) / factor;
    }
}
