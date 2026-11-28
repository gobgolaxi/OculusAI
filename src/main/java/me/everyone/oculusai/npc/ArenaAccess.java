package me.everyone.oculusai.npc;

import com.google.gson.JsonObject;
import java.net.InetAddress;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.generator.ChunkGenerator;
import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;
import org.bukkit.event.inventory.InventoryClickEvent;

final class ArenaAccess implements Listener {
    private static final String WAITING_WORLD = "oculusai_signin";
    private final OculusAI plugin;
    private Location waiting;
    private final Map<UUID, Connection> connections = new ConcurrentHashMap<>();
    private final Map<UUID, Remembered> remembered = new ConcurrentHashMap<>();

    private record Remembered(InetAddress address, String session, long until) {}

    record Profile(String session, String email, String role, String devModel, boolean devWantsTicks) {}

    private static final class Connection {
        final long started = System.nanoTime();
        String session = "";
        boolean resuming;
        boolean polling;
        volatile Profile profile;
    }

    ArenaAccess(OculusAI plugin) {
        this.plugin = plugin;
    }

    boolean enabled() {
        return plugin.config().testServerEnabled()
                && plugin.getConfig().getBoolean("test-server.require-site-login");
    }

    void prepare() {
        if (!enabled()) return;
        World world = Bukkit.getWorld(WAITING_WORLD);
        if (world == null && !plugin.platform().folia()) {
            world = new WorldCreator(WAITING_WORLD)
                    .generateStructures(false)
                    .generator(new ChunkGenerator() {
                        @Override
                        public ChunkData generateChunkData(World world, java.util.Random random,
                                                           int x, int z, BiomeGrid biomes) {
                            return createChunkData(world);
                        }

                        @Override
                        public Location getFixedSpawnLocation(World world, java.util.Random random) {
                            return waitingLocation(world);
                        }
                    }).createWorld();
        }
        if (world != null) {
            world.setSpawnFlags(false, false);
            world.setStorm(false);
            world.setTime(18000);
            world.setGameRule(org.bukkit.GameRule.DO_DAYLIGHT_CYCLE, false);
            world.setGameRule(org.bukkit.GameRule.DO_WEATHER_CYCLE, false);
            waiting = waitingLocation(world);
        } else {
            plugin.getLogger().severe("The official test server sign-in world could not be loaded.");
        }
    }

    private static Location waitingLocation(World world) {
        return new Location(world, 0.5, 160, 0.5);
    }

    void join(Player player) {
        UUID id = player.getUniqueId();
        long now = System.nanoTime();
        remembered.values().removeIf(login -> login.until() <= now);
        Remembered login = remembered.remove(id);
        Connection connection = new Connection();
        if (login != null && login.address().equals(address(player))) {
            connection.session = login.session();
            connection.resuming = true;
        }
        connections.put(id, connection);
        player.setGravity(false);
        player.setFallDistance(0);
        if (!plugin.platform().folia()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other == player) continue;
                player.hidePlayer(plugin, other);
                other.hidePlayer(plugin, player);
            }
        }
        if (!connection.resuming) prompt(player);
        refresh(player);
    }

    private void prompt(Player player) {
        player.sendMessage(message("<gray>Подтверди вход по ссылке в чате."));
    }

    private static InetAddress address(Player player) {
        return player.getAddress() == null ? null : player.getAddress().getAddress();
    }

    void enter(Player player) {
        player.setGravity(true);
        player.setFallDistance(0);
        if (!plugin.platform().folia()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other == player || locked(other)) continue;
                player.showPlayer(plugin, other);
                other.showPlayer(plugin, player);
            }
        }
    }

    private String style(String text) {
        return Msg.parse(plugin.theme().resolveAccent(text));
    }

    private String message(String text) {
        return plugin.config().prefix() + style(text);
    }

    Profile profile(UUID id) {
        Connection connection = connections.get(id);
        return enabled() && connection != null ? connection.profile : null;
    }

    private boolean locked(Player player) {
        return enabled() && profile(player.getUniqueId()) == null;
    }

    void forget(Player player) {
        UUID id = player.getUniqueId();
        Connection connection = connections.remove(id);
        if (connection != null) {
            player.setGravity(true);
            InetAddress address = address(player);
            if (connection.profile != null && address != null) {
                remembered.put(id, new Remembered(address, connection.session,
                        System.nanoTime() + TimeUnit.HOURS.toNanos(12)));
            }
        }
    }

    void clear() {
        connections.clear();
        remembered.clear();
    }

    void refresh(Player player) {
        if (!enabled()) {
            return;
        }
        UUID id = player.getUniqueId();
        Connection connection = connections.computeIfAbsent(id, ignored -> new Connection());
        if (connection.profile == null && System.nanoTime() - connection.started > TimeUnit.MINUTES.toNanos(3)) {
            player.kickPlayer(message("<gray>Время входа истекло. Зайди снова, чтобы получить код."));
            return;
        }
        if (connection.polling) {
            return;
        }
        connection.polling = true;
        boolean start = connection.session.isEmpty();
        JsonObject body = new JsonObject();
        body.addProperty("uuid", id.toString());
        body.addProperty("player", player.getName());
        body.addProperty("session", connection.session);
        plugin.api().arenaLogin(start, body).thenAccept(response -> plugin.platform().onEntity(player, () -> {
            if (!player.isOnline() || connections.get(id) != connection) {
                return;
            }
            connection.polling = false;
            if (response == null) {
                return;
            }
            if (start) {
                connection.session = text(response, "session");
                String code = text(response, "code");
                String challenge = text(response, "challenge");
                if (!connection.session.isEmpty() && !code.isEmpty() && !challenge.isEmpty()) {
                    TextComponent chat = new TextComponent(TextComponent.fromLegacyText(plugin.config().prefix() + " "));
                    TextComponent link = new TextComponent("Открыть oculusai.space");
                    link.setColor(ChatColor.WHITE);
                    link.setUnderlined(true);
                    link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL,
                            plugin.config().site() + "/arena-login#" + challenge));
                    chat.addExtra(link);
                    player.spigot().sendMessage(chat);
                    TextComponent codeMessage = new TextComponent(
                            TextComponent.fromLegacyText(message("<gray>Код входа <accent>" + code) + " "));
                    TextComponent copy = new TextComponent("[Копировать]");
                    copy.setColor(ChatColor.WHITE);
                    copy.setUnderlined(true);
                    copy.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, code));
                    codeMessage.addExtra(copy);
                    player.spigot().sendMessage(codeMessage);
                }
                return;
            }
            switch (text(response, "state")) {
                case "ready" -> {
                    boolean first = connection.profile == null;
                    connection.profile = new Profile(connection.session, text(response, "email"),
                            text(response, "role"), text(response, "dev_model"),
                            response.has("dev_wants_ticks") && response.get("dev_wants_ticks").getAsBoolean());
                    if (first) {
                        player.sendMessage(message(connection.resuming
                                ? "<white>С возвращением. <gray>Загрузка арены…"
                                : "<accent>Вход подтверждён. <gray>Загрузка арены…"));
                        connection.resuming = false;
                        plugin.testServer().enterArena(player);
                    }
                }
                case "expired" -> {
                    if (connection.resuming) {
                        connection.resuming = false;
                        connection.session = "";
                        prompt(player);
                        refresh(player);
                        return;
                    }
                    connection.profile = null;
                    player.kickPlayer(message("<gray>Сессия завершена. Зайди снова, чтобы получить код."));
                }
                default -> { }
            }
        }));
    }

    private static String text(JsonObject object, String field) {
        return object.has(field) && !object.get(field).isJsonNull() ? object.get(field).getAsString() : "";
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void verifyMinecraft(AsyncPlayerPreLoginEvent event) {
        if (!enabled()) return;
        String bind = plugin.getServer().getIp();
        boolean localOffline = plugin.getConfig().getBoolean("test-server.allow-local-offline")
                && ("127.0.0.1".equals(bind) || "::1".equals(bind))
                && event.getAddress().isLoopbackAddress();
        if (waiting == null || (!plugin.getServer().getOnlineMode() && !localOffline)) {
            event.disallow(AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                    message("<gray>Официальный сервер временно недоступен."));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(PlayerSpawnLocationEvent event) {
        if (enabled() && waiting != null) {
            event.setSpawnLocation(waiting.clone());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (locked(event.getPlayer()) && event.getTo() != null && waiting != null
                && !waiting.equals(event.getTo())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        var to = event.getTo();
        var from = event.getFrom();
        if (locked(event.getPlayer()) && to != null
                && (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        if (locked(event.getPlayer())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(message("<gray>Подтверди вход по ссылке в чате."));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventory(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player && locked(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player victim && locked(victim)
                || event instanceof EntityDamageByEntityEvent attack
                    && attack.getDamager() instanceof Player attacker && locked(attacker)) {
            event.setCancelled(true);
        }
    }
}
