package me.everyone.oculusai.player.combat;

import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.core.Platform;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

public final class EntityTracker implements Service {

    public record Tracked(double x, double y, double z, double width, double height,
                          boolean playerLike, UUID worldId, long at) {

        public double centreY() {
            return y + height / 2.0D;
        }
    }

    private static final double EYE_RATIO = 1.62D / 1.8D;

    private static final long HISTORY_MS = 1200L;
    private static final int HISTORY_LIMIT = 24;

    private final OculusAI plugin;
    private final Map<Integer, Tracked> tracked = new ConcurrentHashMap<>();
    private final Map<Integer, Deque<Tracked>> history = new ConcurrentHashMap<>();
    private final Map<Integer, Player> players = new ConcurrentHashMap<>();
    private TickLoop.Handle task;
    private final Map<UUID, Platform.Cancellable> followers = new ConcurrentHashMap<>();

    public EntityTracker(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        if (plugin.platform().folia()) {
            for (Player player : plugin.getServer().getOnlinePlayers()) {
                follow(player);
            }
            return;
        }
        task = plugin.ticks().every(1L, this::sample);
    }

    public void follow(Player player) {
        if (!plugin.platform().folia() || player == null) {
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
        Platform.Cancellable follower = followers.remove(player.getUniqueId());
        if (follower != null) {
            follower.cancel();
        }
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        for (Platform.Cancellable follower : followers.values()) {
            follower.cancel();
        }
        followers.clear();
        tracked.clear();
        history.clear();
        players.clear();
    }

    private final Location scratchLoc = new Location(null, 0.0D, 0.0D, 0.0D);

    private void sample() {
        long now = System.currentTimeMillis();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            sample(player, now, scratchLoc);
        }
    }

    private void sample(Player player) {
        sample(player, System.currentTimeMillis(), new Location(null, 0.0D, 0.0D, 0.0D));
    }

    private void sample(Player player, long now, Location loc) {
        player.getLocation(loc);
        World world = loc.getWorld();
        if (world == null) {
            return;
        }
        players.put(player.getEntityId(), player);
        PlayerData pdata = plugin.data().get(player);
        if (pdata != null) {
            boolean critBlocked = player.isInsideVehicle()
                    || player.isInWater()
                    || player.hasPotionEffect(PotionEffectType.BLINDNESS);
            pdata.updateEntitySnapshot(player.isGliding(), player.isSprinting(),
                    player.getFallDistance(), critBlocked);
        }
        remember(player.getEntityId(), new Tracked(
                loc.getX(), loc.getY(), loc.getZ(),
                player.getWidth(), player.getHeight(), true, world.getUID(),
                now));
    }

    public void track(int entityId, double x, double y, double z, double width,
                      double height, World world) {
        track(entityId, x, y, z, width, height, true, world);
    }

    public void track(int entityId, double x, double y, double z, double width,
                      double height, boolean playerLike, World world) {
        if (world == null) {
            return;
        }
        remember(entityId, new Tracked(x, y, z, width, height, playerLike,
                world.getUID(), System.currentTimeMillis()));
    }

    private void remember(int entityId, Tracked entry) {
        tracked.put(entityId, entry);
        Deque<Tracked> entries = history.computeIfAbsent(entityId, key -> new ArrayDeque<>());
        synchronized (entries) {
            entries.addLast(entry);
            long cutoff = entry.at() - HISTORY_MS;
            while (entries.size() > 1
                    && (entries.peekFirst().at() < cutoff || entries.size() > HISTORY_LIMIT)) {
                entries.removeFirst();
            }
        }
    }

    public boolean playerLike(int entityId) {
        Tracked entry = tracked.get(entityId);
        return entry != null && entry.playerLike();
    }

    public List<Tracked> recent(int entityId) {
        Deque<Tracked> entries = history.get(entityId);
        if (entries == null) {
            return List.of();
        }
        long cutoff = System.currentTimeMillis() - HISTORY_MS;
        synchronized (entries) {
            while (!entries.isEmpty() && entries.peekFirst().at() < cutoff) {
                entries.removeFirst();
            }
            return List.copyOf(entries);
        }
    }

    public void clearHistory(int entityId) {
        history.remove(entityId);
    }

    public void forget(int entityId) {
        tracked.remove(entityId);
        history.remove(entityId);
        players.remove(entityId);
    }

    public Player player(int entityId) {
        Player player = players.get(entityId);
        return player != null && player.isOnline() ? player : null;
    }

    public Tracked get(int entityId) {
        return tracked.get(entityId);
    }

    public record Near(int entityId, Tracked entry, double distance) {
    }

    public Near nearestPlayerLike(Tracked self, int selfId, double maxBlocks) {
        if (self == null) {
            return null;
        }
        double limit = maxBlocks * maxBlocks;
        Near best = null;
        for (Map.Entry<Integer, Tracked> entry : tracked.entrySet()) {
            if (entry.getKey() == selfId) {
                continue;
            }
            Tracked other = entry.getValue();
            if (!other.playerLike() || !other.worldId().equals(self.worldId())) {
                continue;
            }
            double dx = other.x() - self.x();
            double dy = other.centreY() - (self.y() + self.height() * EYE_RATIO);
            double dz = other.z() - self.z();
            double squared = dx * dx + dy * dy + dz * dz;
            if (squared > limit) {
                continue;
            }
            if (best == null || squared < best.distance() * best.distance()) {
                best = new Near(entry.getKey(), other, Math.sqrt(squared));
            }
        }
        return best;
    }

    public int countPlayerLike(Tracked self, int selfId, double maxBlocks) {
        if (self == null) {
            return 0;
        }
        double limit = maxBlocks * maxBlocks;
        int count = 0;
        for (Map.Entry<Integer, Tracked> entry : tracked.entrySet()) {
            if (entry.getKey() == selfId) {
                continue;
            }
            Tracked other = entry.getValue();
            if (!other.playerLike() || !other.worldId().equals(self.worldId())) {
                continue;
            }
            double dx = other.x() - self.x();
            double dy = other.centreY() - (self.y() + self.height() * EYE_RATIO);
            double dz = other.z() - self.z();
            if (dx * dx + dy * dy + dz * dz <= limit) {
                count++;
            }
        }
        return count;
    }

    public void forget(Player player) {
        forget(player.getEntityId());
    }
}
