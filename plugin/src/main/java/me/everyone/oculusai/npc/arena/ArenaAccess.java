package me.everyone.oculusai.npc.arena;

import com.google.gson.JsonObject;
import java.io.IOException;
import java.net.InetAddress;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.text.Msg;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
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
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.spigotmc.event.player.PlayerSpawnLocationEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

final class ArenaAccess implements Listener {
    private static final String WAITING_WORLD = "oculusai_signin";
    private static final String COMMAND_NAMESPACE = "oculusai";
    private static final String LOCAL_SESSION = "__local__";
    private final OculusAI plugin;
    private final List<Command> passwordCommands = new ArrayList<>();
    private Location waiting;
    private ArenaPasswords passwords;
    private final Map<UUID, Connection> connections = new ConcurrentHashMap<>();
    private final Map<UUID, Remembered> remembered = new ConcurrentHashMap<>();

    private record Remembered(
            InetAddress address,
            String session,
            long until,
            String email,
            String role,
            String devModel,
            boolean devWantsTicks
    ) {}

    record Profile(String session, String email, String role, String devModel, boolean devWantsTicks) {}

    private static final class Connection {
        final long started = System.nanoTime();
        String session = "";
        boolean resuming;
        boolean polling;
        boolean hadAllowFlight;
        boolean grantedTempFlight;
        long nextPasswordAttempt;
        volatile Profile profile;
    }

    ArenaAccess(OculusAI plugin) {
        this.plugin = plugin;
    }

    boolean enabled() {
        return plugin.config().testServerEnabled()
                && (localLogin() || plugin.getConfig().getBoolean("test-server.require-site-login"));
    }

    boolean localLogin() {
        return plugin.getConfig().getBoolean("test-server.require-password-login");
    }

    void prepare() {
        if (!enabled()) return;
        loadRememberedSessions();
        if (localLogin()) {
            if (plugin.getServer().spigot().getSpigotConfig().getBoolean("commands.log", true)) {
                plugin.getLogger().severe("Disable commands.log in spigot.yml before enabling arena password login.");
                return;
            }
            try {
                passwords = new ArenaPasswords(plugin.getDataFolder().toPath().resolve("arena-accounts.properties"));
            } catch (IOException | IllegalArgumentException failure) {
                plugin.getLogger().severe("Could not load the arena password store.");
                return;
            }
        }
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
            setBooleanRule(world, "doDaylightCycle", false);
            setBooleanRule(world, "doWeatherCycle", false);
            waiting = waitingLocation(world);
            ensureWaitingFloor(world);
            if (localLogin()) {
                registerPasswordCommand("register", "reg", true);
                registerPasswordCommand("login", "l", false);
            }
        } else {
            plugin.getLogger().severe("The official test server sign-in world could not be loaded.");
        }
    }

    @SuppressWarnings("unchecked")
    private static void setBooleanRule(World world, String name, boolean value) {
        org.bukkit.GameRule<?> rule = org.bukkit.GameRule.getByName(name);
        if (rule != null && rule.getType() == Boolean.class) {
            world.setGameRule((org.bukkit.GameRule<Boolean>) rule, value);
        }
    }

    private static Location waitingLocation(World world) {
        return new Location(world, 0.5, 160, 0.5);
    }

    private static void ensureWaitingFloor(World world) {
        if (world != null) {
            world.getBlockAt(0, 159, 0).setType(org.bukkit.Material.BARRIER, false);
        }
    }

    void restoreOnlinePlayers() {
        if (!enabled()) return;
        long now = System.currentTimeMillis();
        if (remembered.values().removeIf(login -> login.until() <= now)) {
            saveRememberedSessions();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            Remembered login = remembered.get(id);
            InetAddress addr = address(player);
            if (login == null || login.until() <= now) continue;
            if (login.address() != null && addr != null && !login.address().equals(addr)) continue;
            Connection connection = new Connection();
            if (localLogin()) {
                if (!LOCAL_SESSION.equals(login.session())) continue;
                connection.session = LOCAL_SESSION;
                connection.profile = new Profile("", "", "", "", false);
                connections.put(id, connection);
                restoreFlight(player, connection);
            } else {
                if (login.session().isEmpty() || LOCAL_SESSION.equals(login.session())) continue;
                connection.session = login.session();
                connection.resuming = true;
                if (!login.email().isEmpty()) {
                    connection.profile = new Profile(login.session(), login.email(), login.role(),
                            login.devModel(), login.devWantsTicks());
                }
                connections.put(id, connection);
                restoreFlight(player, connection);
                refresh(player);
            }
        }
    }

    void join(Player player) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        if (remembered.values().removeIf(login -> login.until() <= now)) {
            saveRememberedSessions();
        }
        Remembered login = remembered.get(id);
        InetAddress addr = address(player);
        boolean addressOk = login != null && (login.address() == null || addr == null || login.address().equals(addr));
        Connection connection = new Connection();
        if (addressOk && localLogin() && LOCAL_SESSION.equals(login.session())) {
            connection.session = LOCAL_SESSION;
            connection.profile = new Profile("", "", "", "", false);
            connections.put(id, connection);
            plugin.testServer().enterArena(player);
            return;
        }
        if (addressOk && !localLogin() && !login.session().isEmpty() && !LOCAL_SESSION.equals(login.session())) {
            connection.session = login.session();
            connection.resuming = true;
            if (!login.email().isEmpty()) {
                connection.profile = new Profile(login.session(), login.email(), login.role(),
                        login.devModel(), login.devWantsTicks());
                connections.put(id, connection);
                plugin.testServer().enterArena(player);
                refresh(player);
                return;
            }
        }
        connections.put(id, connection);
        if (waiting != null) {
            ensureWaitingFloor(waiting.getWorld());
        }
        connection.hadAllowFlight = player.getAllowFlight();
        if (!connection.hadAllowFlight) {
            player.setAllowFlight(true);
            connection.grantedTempFlight = true;
        }
        player.setGravity(false);
        player.setFallDistance(0);
        if (!plugin.platform().folia()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other == player) continue;
                player.hidePlayer(plugin, other);
                other.hidePlayer(plugin, player);
            }
        }
        if (localLogin()) promptPassword(player);
        if (localLogin()) player.updateCommands();
        refresh(player);
    }

    private void promptPassword(Player player) {
        player.sendMessage(message("<white>" + passwordCommand(player)));
    }

    String passwordCommand(Player player) {
        return passwords != null && passwords.registered(accountName(player))
                ? "/login пароль  •  /l пароль" : "/register пароль  •  /reg пароль";
    }

    private static String accountName(Player player) {
        return player.getName().toLowerCase(Locale.ROOT);
    }

    private static InetAddress address(Player player) {
        return player.getAddress() == null ? null : player.getAddress().getAddress();
    }

    void enter(Player player) {
        Connection connection = connections.get(player.getUniqueId());
        restoreFlight(player, connection);
        player.setGravity(true);
        player.setFallDistance(0);
        if (localLogin()) player.updateCommands();
        if (!plugin.platform().folia()) {
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other == player || locked(other)) continue;
                player.showPlayer(plugin, other);
                other.showPlayer(plugin, player);
            }
        }
    }

    private static void restoreFlight(Player player, Connection connection) {
        if (connection != null && connection.grantedTempFlight) {
            connection.grantedTempFlight = false;
            org.bukkit.GameMode mode = player.getGameMode();
            if (mode != org.bukkit.GameMode.CREATIVE && mode != org.bukkit.GameMode.SPECTATOR
                    && !connection.hadAllowFlight) {
                player.setFlying(false);
                player.setAllowFlight(false);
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

    boolean locked(Player player) {
        return enabled() && profile(player.getUniqueId()) == null;
    }

    Location waitingSpawn() {
        return waiting == null ? null : waiting.clone();
    }

    void forget(Player player) {
        UUID id = player.getUniqueId();
        Connection connection = connections.remove(id);
        if (connection != null) {
            restoreFlight(player, connection);
            player.setGravity(true);
            InetAddress address = address(player);
            if (connection.profile != null && address != null) {
                String session = localLogin() ? LOCAL_SESSION : connection.session;
                if (session != null && !session.isEmpty()) {
                    Profile p = connection.profile;
                    remembered.put(id, new Remembered(address, session,
                            System.currentTimeMillis() + TimeUnit.HOURS.toMillis(12),
                            p.email(), p.role(), p.devModel(), p.devWantsTicks()));
                    saveRememberedSessions();
                }
            }
        }
    }

    void clear() {
        long until = System.currentTimeMillis() + TimeUnit.HOURS.toMillis(12);
        for (var entry : connections.entrySet()) {
            Connection c = entry.getValue();
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p != null) {
                restoreFlight(p, c);
                p.setGravity(true);
            }
            if (c.profile != null) {
                String session = localLogin() ? LOCAL_SESSION : c.session;
                InetAddress addr = p != null ? address(p) : null;
                if (addr != null && session != null && !session.isEmpty()) {
                    Profile prof = c.profile;
                    remembered.put(entry.getKey(), new Remembered(addr, session, until,
                            prof.email(), prof.role(), prof.devModel(), prof.devWantsTicks()));
                }
            }
        }
        saveRememberedSessions();
        if (!passwordCommands.isEmpty()) {
            var commands = plugin.getServer().getCommandMap();
            commands.getKnownCommands().values().removeIf(passwordCommands::contains);
            passwordCommands.forEach(command -> command.unregister(commands));
            passwordCommands.clear();
        }
        connections.clear();
        remembered.clear();
        waiting = null;
        passwords = null;
    }

    private java.nio.file.Path sessionsFile() {
        return plugin.getDataFolder().toPath().resolve("arena-sessions.properties");
    }

    private void loadRememberedSessions() {
        java.nio.file.Path path = sessionsFile();
        if (!java.nio.file.Files.isRegularFile(path)) return;
        java.util.Properties props = new java.util.Properties();
        try (var in = java.nio.file.Files.newInputStream(path)) {
            props.load(in);
        } catch (IOException ignored) {
            return;
        }
        long now = System.currentTimeMillis();
        for (String key : props.stringPropertyNames()) {
            try {
                UUID id = UUID.fromString(key);
                String[] parts = props.getProperty(key, "").split("\\|", -1);
                if (parts.length < 3) continue;
                long until = Long.parseLong(parts[2]);
                if (until <= now || parts[1].isEmpty()) continue;
                InetAddress addr = InetAddress.getByName(parts[0]);
                String email = parts.length >= 4 ? parts[3] : "";
                String role = parts.length >= 5 ? parts[4] : "";
                String devModel = parts.length >= 6 ? parts[5] : "";
                boolean devWantsTicks = parts.length >= 7 && Boolean.parseBoolean(parts[6]);
                remembered.put(id, new Remembered(addr, parts[1], until, email, role, devModel, devWantsTicks));
            } catch (Exception ignored) {
            }
        }
    }

    private static String safeField(String value) {
        return value == null ? "" : value.replace('|', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private void saveRememberedSessions() {
        long now = System.currentTimeMillis();
        java.util.Properties props = new java.util.Properties();
        for (var entry : remembered.entrySet()) {
            Remembered r = entry.getValue();
            if (r.until() <= now || r.session() == null || r.session().isEmpty() || r.address() == null) continue;
            props.setProperty(entry.getKey().toString(),
                    r.address().getHostAddress() + "|" + safeField(r.session()) + "|" + r.until()
                            + "|" + safeField(r.email()) + "|" + safeField(r.role())
                            + "|" + safeField(r.devModel()) + "|" + r.devWantsTicks());
        }
        try {
            java.nio.file.Path path = sessionsFile();
            java.nio.file.Files.createDirectories(path.getParent());
            try (var out = java.nio.file.Files.newOutputStream(path)) {
                props.store(out, "OculusAI persisted arena sessions");
            }
        } catch (IOException ignored) {
        }
    }

    private void registerPasswordCommand(String name, String alias, boolean register) {
        Command command = new Command(name, "", "/" + name + " <пароль>", List.of(alias)) {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                if (sender instanceof Player player && localLogin() && locked(player)) {
                    authenticate(player, args, register);
                }
                return true;
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                return List.of();
            }
        };
        plugin.getServer().getCommandMap().register(COMMAND_NAMESPACE, command);
        passwordCommands.add(command);
    }

    private boolean isPasswordCommand(String label) {
        return passwordCommands.contains(plugin.getServer().getCommandMap().getCommand(label));
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCommandSend(PlayerCommandSendEvent event) {
        if (!enabled() || !localLogin()) return;
        boolean pending = locked(event.getPlayer());
        event.getCommands().removeIf(label -> pending
                ? label.indexOf(':') >= 0 || !isPasswordCommand(label) : isPasswordCommand(label));
    }

    void refresh(Player player) {
        if (!enabled()) {
            return;
        }
        UUID id = player.getUniqueId();
        Connection connection = connections.computeIfAbsent(id, ignored -> new Connection());
        if (connection.profile == null && System.nanoTime() - connection.started > TimeUnit.MINUTES.toNanos(3)) {
            player.kickPlayer(message("<gray>Время входа истекло. Зайди снова."));
            return;
        }
        if (localLogin() || connection.polling) {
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
                    TextComponent chat = new TextComponent(TextComponent.fromLegacyText(
                            message("<white>Войдите на сайт: ")));
                    TextComponent link = new TextComponent(TextComponent.fromLegacyText(
                            style("<accent><underlined>oculusai.space</underlined>")));
                    link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL,
                            plugin.config().site() + "/arena-login#" + challenge));
                    chat.addExtra(link);
                    chat.addExtra(new TextComponent(TextComponent.fromLegacyText(
                            style("<white> и вставьте туда код: "))));
                    TextComponent copy = new TextComponent(TextComponent.fromLegacyText(
                            style("<accent><underlined>" + code + "</underlined>")));
                    copy.setClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, code));
                    chat.addExtra(copy);
                    player.spigot().sendMessage(chat);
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
                        connection.resuming = false;
                        InetAddress addr = address(player);
                        if (addr != null && connection.session != null && !connection.session.isEmpty()) {
                            Profile prof = connection.profile;
                            remembered.put(id, new Remembered(addr, connection.session,
                                    System.currentTimeMillis() + TimeUnit.HOURS.toMillis(12),
                                    prof.email(), prof.role(), prof.devModel(), prof.devWantsTicks()));
                            saveRememberedSessions();
                        }
                        plugin.testServer().enterArena(player);
                    }
                }
                case "expired" -> {
                    if (connection.resuming) {
                        connection.resuming = false;
                        connection.session = "";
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
        boolean allowOffline = plugin.getConfig().getBoolean("test-server.allow-local-offline");
        if (waiting == null || (!plugin.getServer().getOnlineMode() && !allowOffline)) {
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
        Player player = event.getPlayer();
        if (locked(player)) {
            String label = event.getMessage().substring(1).split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
            if (localLogin() && isPasswordCommand(label)) return;
            event.setCancelled(true);
            if (localLogin()) promptPassword(player);
        }
    }

    private void authenticate(Player player, String[] args, boolean register) {
        Connection connection = connections.get(player.getUniqueId());
        ArenaPasswords store = passwords;
        if (connection == null || connection.polling || store == null) return;
        String name = accountName(player);
        boolean registered = store.registered(name);
        if (register == registered || args.length < 1 || args.length > (register ? 2 : 1)) {
            promptPassword(player);
            return;
        }
        String password = args[0];
        if (register && (password.length() < 8 || password.length() > 128
                || (args.length == 2 && !password.equals(args[1])))) {
            player.sendMessage(message("<white>Пароль должен содержать от 8 до 128 символов. Повтор должен совпадать."));
            return;
        }
        long now = System.nanoTime();
        if (password.length() > 128 || (connection.nextPasswordAttempt != 0 && now < connection.nextPasswordAttempt)) {
            return;
        }
        connection.nextPasswordAttempt = now + TimeUnit.SECONDS.toNanos(2);
        connection.polling = true;
        UUID id = player.getUniqueId();
        CompletableFuture.supplyAsync(() -> {
            try {
                return register ? store.register(name, password) : store.verify(name, password);
            } catch (IOException | GeneralSecurityException | RuntimeException failure) {
                return null;
            }
        }, plugin.worker().executor()).thenAccept(accepted -> plugin.platform().onEntity(player, () -> {
            if (!player.isOnline() || connections.get(id) != connection) return;
            connection.polling = false;
            if (accepted == null) {
                player.sendMessage(message("<white>Вход временно недоступен. Попробуй ещё раз."));
            } else if (accepted) {
                connection.session = LOCAL_SESSION;
                connection.profile = new Profile("", "", "", "", false);
                InetAddress addr = address(player);
                if (addr != null) {
                    remembered.put(id, new Remembered(addr, LOCAL_SESSION,
                            System.currentTimeMillis() + TimeUnit.HOURS.toMillis(12),
                            "", "", "", false));
                    saveRememberedSessions();
                }
                plugin.testServer().enterArena(player);
            } else if (register) {
                promptPassword(player);
            } else {
                player.sendMessage(message("<white>Неверный пароль."));
            }
        }));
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
    public void onChat(AsyncPlayerChatEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && locked(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (locked(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && locked(player)) event.setCancelled(true);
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
