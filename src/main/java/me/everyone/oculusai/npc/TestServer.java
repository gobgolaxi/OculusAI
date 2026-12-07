package me.everyone.oculusai.npc;

import com.destroystokyo.paper.event.player.PlayerAdvancementCriterionGrantEvent;

import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.storage.DatasetStore;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.util.player.PlayerData;
import me.everyone.oculusai.util.core.Msg;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.server.ServerListPingEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import me.everyone.oculusai.util.ui.Sidebar;
import me.everyone.oculusai.util.ui.TabStyle;

public final class TestServer implements Service, Listener {

    private final OculusAI plugin;

    private World world;
    private final List<Entity> welcomeGuide = new CopyOnWriteArrayList<>();
    private final java.util.Map<UUID, EnderCrystal> arenaCrystals = new java.util.concurrent.ConcurrentHashMap<>();
    private static final double MAX_CRYSTAL_DAMAGE = 2.0D;
    private static final String BUILD_PERMISSION = "oculusai.testserver.build";
    private CitadelArena citadel;
    private TickLoop.Handle crystalSweep;
    private volatile Location citadelSpawn;
    private CompletableFuture<Void> arenaBuild = CompletableFuture.completedFuture(null);
    private TickLoop.Handle scoreboardTask;
    private Runnable unregisterTabStyle = () -> {};
    private me.everyone.oculusai.util.core.Platform.Cancellable mobSweep;
    private final java.util.concurrent.atomic.AtomicBoolean scoreboardWarned =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static final double PURGE_RADIUS = 96.0D;
    private final ArenaAccess access;
    private final java.util.Map<UUID, Sidebar> sidebars = new java.util.concurrent.ConcurrentHashMap<>();

    public TestServer(OculusAI plugin) {
        this.plugin = plugin;
        this.access = new ArenaAccess(plugin);
    }

    @EventHandler
    public void onServerPing(ServerListPingEvent event) {
        if (!plugin.config().testServerEnabled()) {
            return;
        }
        var theme = plugin.theme().current();
        String p = theme == null ? "#00c6ff" : theme.primary();
        String s = theme == null ? "#0072ff" : theme.secondary();
        String line1 = "         <gradient:" + p + ":" + s + "><bold>OculusAI</bold></gradient>"
                + " <dark_gray>| <gradient:#ffffff:#a1a1aa>Test Arena</gradient>"
                + " <dark_gray>[<white>1.16.5-1.21+<dark_gray>]";
        String line2 = "      <gradient:#d4d4d8:#71717a>ML Anti-Cheat</gradient>"
                + " <dark_gray>» <gradient:" + p + ":" + s + ">oculusai.space</gradient>";
        event.setMotd(Msg.parse(line1) + "\n" + Msg.parse(line2));
    }

    @Override
    public void enable() {
        if (!plugin.config().testServerEnabled()) {
            return;
        }

        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        world = flatWorld();
        if (world == null) {
            plugin.getLogger().warning("The test arena is on but world \""
                    + plugin.config().testServerWorld() + "\" is not loaded, and Folia"
                    + " cannot create a world while running. Folia loads the world named"
                    + " by level-name in server.properties and its nether and end, and"
                    + " nothing else - a world folder sitting in the server directory is"
                    + " never picked up. So either make the arena that world"
                    + " (level-name=" + plugin.config().testServerWorld() + ", which is"
                    + " what a dedicated test box wants anyway), or set"
                    + " test-server.enabled: false.");
            return;
        }
        Location sweepCenter = world.getSpawnLocation();
        if (plugin.getConfig().getBoolean("test-server.built-in-arena", false)) {
            CitadelArena arena = new CitadelArena(plugin, world);
            citadel = arena;
            sweepCenter = arena.spawn();
            try {
                arenaBuild = arena.build().handle((ignored, failure) -> {
                    if (failure == null) {
                        citadelSpawn = arena.spawn();
                        plugin.platform().onGlobal(() -> {
                            int number = 1;
                            for (Location station : arena.stations()) {
                                plugin.npcs().spawnStation(station, "Target" + number++);
                            }
                            plugin.getLogger().info("Citadel Duel Court: four training targets registered");
                        });
                        createWelcomeGuide(citadelSpawn);
                        plugin.getLogger().info("Citadel arena ready at " + citadelSpawn.getBlockX()
                                + ", " + citadelSpawn.getBlockY() + ", " + citadelSpawn.getBlockZ());
                    } else {
                        plugin.getLogger().log(Level.WARNING, "Could not build the Citadel arena", failure);
                    }
                    return null;
                });
            } catch (RuntimeException failure) {
                plugin.getLogger().log(Level.WARNING, "Could not build the Citadel arena", failure);
            }
        }
        unregisterTabStyle = TabStyle.register(plugin);
        access.prepare();
        Bukkit.getPluginManager().registerEvents(access, plugin);

        int ticks = plugin.config().testServerScoreboardTicks();
        scoreboardTask = plugin.ticks().every(ticks, this::refreshAll);
        crystalSweep = plugin.ticks().every(200L, this::clearCrystals);

        Location at = sweepCenter;
        plugin.platform().onRegion(at, () -> purge(at));
        mobSweep = plugin.platform().regionRepeating(at, 20L, 20L, () -> purge(at));
    }

    @Override
    public void disable() {
        if (crystalSweep != null) {
            crystalSweep.cancel();
            crystalSweep = null;
        }
        arenaCrystals.clear();
        for (Entity line : welcomeGuide) {
            plugin.platform().onEntity(line, line::remove);
        }
        welcomeGuide.clear();
        if (scoreboardTask != null) {
            scoreboardTask.cancel();
            scoreboardTask = null;
        }
        sidebars.clear();
        unregisterTabStyle.run();
        unregisterTabStyle = () -> {};
        if (mobSweep != null) {
            mobSweep.cancel();
            mobSweep = null;
        }
        org.bukkit.event.HandlerList.unregisterAll(access);
        access.clear();
        clearDummies();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        if (!plugin.config().testServerEnabled() || world == null) {
            return;
        }
        event.setJoinMessage(null);
        Player player = event.getPlayer();
        if (access.enabled()) {
            access.join(player);
            applyScoreboard(player);
        } else {
            plugin.ticks().after(20L, () -> resetPlayer(player));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        access.forget(event.getPlayer());
        sidebars.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArenaAdvancement(PlayerAdvancementCriterionGrantEvent event) {
        if (plugin.config().testServerEnabled() && event.getPlayer().getWorld() == world) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        if (!plugin.config().testServerEnabled() || world == null) {
            return;
        }
        event.getDrops().clear();
        event.setDroppedExp(0);
        event.setKeepInventory(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        if (!plugin.config().testServerEnabled() || world == null) {
            return;
        }
        Player player = event.getPlayer();
        if (access.locked(player)) {
            Location waitingSpawn = access.waitingSpawn();
            if (waitingSpawn != null) event.setRespawnLocation(waitingSpawn);
            return;
        }
        event.setRespawnLocation(spawnLocation());
        plugin.mainThread().run(() -> resetPlayer(player));
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (!plugin.config().testServerEnabled() || world == null
                || !event.getEntity().getWorld().equals(world)) {
            return;
        }
        if (event.getSpawnReason() != CreatureSpawnEvent.SpawnReason.CUSTOM) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrystalExplode(EntityExplodeEvent event) {
        if (inArena(event.getLocation().getWorld()) && event.getEntity() instanceof EnderCrystal) {
            event.blockList().clear();
            event.setYield(0);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlaceBlock(BlockPlaceEvent event) {
        var block = event.getBlockPlaced();
        if (inArena(block.getWorld()) && (citadel == null || block.getType() != Material.OBSIDIAN
                || !citadel.crystalBuildingArea(block.getLocation())
                || !event.getPlayer().hasPermission(BUILD_PERMISSION))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreakBlock(BlockBreakEvent event) {
        var block = event.getBlock();
        if (inArena(block.getWorld()) && (citadel == null || block.getType() != Material.OBSIDIAN
                || !citadel.crystalBuildingArea(block.getLocation())
                || !event.getPlayer().hasPermission(BUILD_PERMISSION))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrystalPlace(EntityPlaceEvent event) {
        if (event.getEntity() instanceof EnderCrystal crystal && inArena(crystal.getWorld())) {
            if (citadel == null || !citadel.crystalBuildingArea(crystal.getLocation())
                    || (event.getPlayer() != null && !event.getPlayer().hasPermission(BUILD_PERMISSION))) {
                event.setCancelled(true);
            } else {
                arenaCrystals.put(crystal.getUniqueId(), crystal);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCrystalSpawn(EntitySpawnEvent event) {
        if (event.getEntity() instanceof EnderCrystal crystal && inArena(crystal.getWorld())) {
            arenaCrystals.put(crystal.getUniqueId(), crystal);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(ChunkLoadEvent event) {
        if (inArena(event.getWorld())) {
            for (Entity entity : event.getChunk().getEntities()) {
                if (entity instanceof EnderCrystal crystal) {
                    arenaCrystals.put(crystal.getUniqueId(), crystal);
                }
            }
        }
    }

    private void clearCrystals() {
        if (citadel != null && citadelSpawn != null) {
            citadel.clearPracticeBlocks();
        }
        if (!plugin.platform().folia()) {
            for (EnderCrystal crystal : world.getEntitiesByClass(EnderCrystal.class)) {
                crystal.remove();
            }
            arenaCrystals.clear();
            return;
        }
        arenaCrystals.forEach((id, crystal) -> {
            if (arenaCrystals.remove(id, crystal)) {
                plugin.platform().onEntity(crystal, () -> {
                    if (inArena(crystal.getWorld())) {
                        crystal.remove();
                    }
                });
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrystalDamage(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof EnderCrystal && event.getEntity() instanceof Player player
                && inArena(player.getWorld())) {
            event.setDamage(Math.min(event.getDamage(), MAX_CRYSTAL_DAMAGE));
        }
    }

    private boolean inArena(World candidate) {
        return plugin.config().testServerEnabled() && world != null && world.equals(candidate);
    }

    private void createWelcomeGuide(Location spawn) {
        Location center = spawn.clone().add(0, 1.65D, -3.0D);
        List<String> text = List.of(
                "<gradient:#d6a85d:#f6dc9e><bold>OCULUSAI  /  CITADEL</bold></gradient>",
                "<accent>/ai npc <white>— спарринг с ботом",
                "<accent>/ai npc still <white>— неподвижная мишень",
                "<accent>/ai npc clear <white>— убрать своих ботов"
        );
        plugin.platform().onRegion(center, () -> {
            welcomeGuide.addAll(ArenaGuide.spawn(center, text.stream()
                    .map(line -> Msg.parse(plugin.theme().resolveAccent(line))).toList()));
            plugin.getLogger().info("Citadel welcome guide ready");
        });
    }

    private static final int REGEN_AMPLIFIER = 1;

    void enterArena(Player player) {
        resetPlayer(player);
    }

    private void resetPlayer(Player player) {
        arenaBuild.thenRun(() -> plugin.platform().onEntity(player, () -> {
            if (!player.isOnline() || access.locked(player)) {
                return;
            }
            plugin.platform().teleport(player, spawnLocation(), () -> {
                if (access.enabled()) access.enter(player);
                kitOut(player);
                applyScoreboard(player);
            });
        }));
    }

    private void kitOut(Player player) {
        player.setGameMode(GameMode.SURVIVAL);
        player.setHealth(player.getMaxHealth());
        player.setFoodLevel(20);
        player.setSaturation(20.0F);
        player.setFireTicks(0);
        player.getInventory().clear();
        giveKit(player.getInventory());
        applyEternalRegen(player);
        applyScoreboard(player);
    }

    private void applyEternalRegen(Player player) {
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION,
                1_000_000, REGEN_AMPLIFIER, true, false, true), true);
    }

    private Location spawnLocation() {
        Location arena = citadelSpawn;
        if (arena != null) {
            return arena.clone();
        }
        return world.getSpawnLocation().clone().add(0.5D, 0.0D, 0.5D);
    }

    private World flatWorld() {
        String name = plugin.config().testServerWorld();
        World existing = Bukkit.getWorld(name);
        if (existing != null) {
            existing.setSpawnFlags(false, false);
            return existing;
        }
        if (plugin.platform().folia()) {
            return null;
        }

        World created = new WorldCreator(name)
                .type(WorldType.FLAT)
                .environment(World.Environment.NORMAL)
                .generateStructures(false)
                .createWorld();
        if (created != null) {
            created.setStorm(false);
            created.setThundering(false);
            created.setTime(6000L);
            created.setSpawnFlags(false, false);
        }
        return created;
    }

    private void purge(Location around) {
        if (world == null || around == null) {
            return;
        }
        if (!plugin.platform().folia()) {
            for (LivingEntity entity : world.getLivingEntities()) {
                if (!(entity instanceof Player) && !welcomeGuide.contains(entity)) {
                    entity.remove();
                }
            }
            return;
        }
        for (org.bukkit.entity.Entity entity
                : world.getNearbyEntities(around, PURGE_RADIUS, PURGE_RADIUS, PURGE_RADIUS)) {
            if (entity instanceof LivingEntity && !(entity instanceof Player) && !welcomeGuide.contains(entity)) {
                entity.remove();
            }
        }
    }

    private void giveKit(PlayerInventory inventory) {
        inventory.setHelmet(enchant(new ItemStack(Material.NETHERITE_HELMET)));
        inventory.setChestplate(enchant(new ItemStack(Material.NETHERITE_CHESTPLATE)));
        inventory.setLeggings(enchant(new ItemStack(Material.NETHERITE_LEGGINGS)));
        inventory.setBoots(enchant(new ItemStack(Material.NETHERITE_BOOTS)));

        ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta swordMeta = sword.getItemMeta();
        swordMeta.addEnchant(enchantment("sharpness"), 5, true);
        swordMeta.addEnchant(enchantment("unbreaking"), 3, true);
        sword.setItemMeta(swordMeta);

        ItemStack bow = new ItemStack(Material.BOW);
        ItemMeta bowMeta = bow.getItemMeta();
        bowMeta.addEnchant(enchantment("power"), 5, true);
        bowMeta.addEnchant(enchantment("infinity"), 1, true);
        bowMeta.addEnchant(enchantment("unbreaking"), 3, true);
        bow.setItemMeta(bowMeta);

        inventory.addItem(
                sword,
                bow,
                new ItemStack(Material.ARROW, 64),
                new ItemStack(Material.OBSIDIAN, 64),
                new ItemStack(Material.END_CRYSTAL, 64),
                new ItemStack(Material.ENDER_PEARL, 16),
                new ItemStack(Material.GOLDEN_APPLE, 8),
                new ItemStack(Material.GOLDEN_CARROT, 64));
    }

    private ItemStack enchant(ItemStack armor) {
        ItemMeta meta = armor.getItemMeta();
        meta.addEnchant(enchantment("protection"), 4, true);
        meta.addEnchant(enchantment("unbreaking"), 3, true);
        meta.setUnbreakable(true);
        armor.setItemMeta(meta);
        return armor;
    }

    private Enchantment enchantment(String key) {
        return Enchantment.getByKey(NamespacedKey.minecraft(key));
    }

    public int spawnDummies(Player player, int count) {
        return spawnDummies(player, count, NpcOptions.DEFAULT);
    }

    public int spawnDummies(Player player, int count, NpcOptions options) {
        return plugin.npcs().spawn(player, count, options);
    }

    public void clearDummies() {
        plugin.npcs().clearAll();
    }

    public void removeDummy(UUID id) {
        plugin.npcs().remove(id);
    }

    public int dummyCount() {
        return plugin.npcs().count();
    }

    public boolean isDummy(UUID id) {
        return plugin.npcs().isNpc(id);
    }

    public NpcOptions optionsOf(UUID id) {
        return plugin.npcs().optionsOf(id);
    }

    public void updateOptions(UUID id, NpcOptions options) {
        plugin.npcs().updateOptions(id, options);
    }

    public void refreshScoreboards() {
        if (plugin.config().testServerEnabled()) {
            refreshAll();
        }
    }

    private void refreshAll() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            plugin.platform().onEntity(player, () -> {
                access.refresh(player);
                if (access.enabled() && access.profile(player.getUniqueId()) == null) {
                    applyScoreboard(player);
                    return;
                }
                if (!inArena(player.getWorld())) {
                    return;
                }
                refill(player.getInventory(), Material.OBSIDIAN);
                refill(player.getInventory(), Material.END_CRYSTAL);
                PotionEffect existingRegen = player.getPotionEffect(PotionEffectType.REGENERATION);
                if (existingRegen == null
                        || existingRegen.getAmplifier() < REGEN_AMPLIFIER
                        || (existingRegen.getDuration() >= 0 && existingRegen.getDuration() < 12000)) {
                    applyEternalRegen(player);
                }
                applyScoreboard(player);
            });
        }
    }

    private static void refill(PlayerInventory inventory, Material material) {
        int count = 0;
        for (ItemStack item : inventory.getStorageContents()) {
            if (item != null && item.getType() == material) {
                count += item.getAmount();
            }
        }
        ItemStack offHand = inventory.getItemInOffHand();
        if (offHand.getType() == material) {
            count += offHand.getAmount();
        }
        if (count < material.getMaxStackSize()) {
            inventory.addItem(new ItemStack(material, material.getMaxStackSize() - count));
        }
    }

    private void applyScoreboard(Player player) {
        ArenaAccess.Profile profile = access.profile(player.getUniqueId());
        boolean pending = access.enabled() && profile == null;
        String title = plugin.resourcePack().logo(player) + plugin.theme().title("");
        String model = modelLabel(profile);
        if (plugin.platform().folia()) {
            if (scoreboardWarned.compareAndSet(false, true)) {
                plugin.getLogger().info("Folia has no scoreboards, so the test arena runs"
                        + " without its sidebar. Everything else in the arena works;"
                        + " /oai prob and /oai monitor say the same things.");
            }
            return;
        }
        Sidebar sidebar = sidebars.computeIfAbsent(player.getUniqueId(), ignored -> new Sidebar(title));
        sidebar.title(title);
        sidebar.lines(pending && access.localLogin() ? List.of(
                " ", section("Вход на сервер"), Msg.parse("<white>  " + access.passwordCommand(player)))
                : pending ? List.of(
                " ",
                section("Вход на сервер"),
                sidebarValue("Сайт", "oculusai.space")) : arenaLines(player, profile, model));
        sidebar.show(player);
    }

    private String modelLabel(ArenaAccess.Profile profile) {
        String name = plugin.api().activeModelName();
        if (name != null && !name.isBlank()) {
            return name.startsWith("Oculus ") ? name.substring("Oculus ".length()).trim() : name;
        }
        String choice = plugin.api().activeModelChoice();
        if (choice == null || choice.isBlank()) {
            choice = plugin.api().serviceModel();
        }
        if (choice != null && !choice.isBlank()) {
            return Character.toUpperCase(choice.charAt(0)) + choice.substring(1);
        }
        if (profile != null && !profile.devModel().isEmpty()) {
            return "Dev";
        }
        return "Pro";
    }

    private List<String> profileLines(ArenaAccess.Profile profile) {
        return List.of(section("Profile"), Msg.parse("<white>  ") + profile.email(),
                sidebarValue("Role", profile.role()));
    }

    private String section(String title) {
        return plugin.theme().accent("┃ ") + Msg.parse("<white><bold>" + title + "</bold>");
    }

    private String sidebarValue(String label, String value) {
        return Msg.parse("<gray>  " + label + " <dark_gray>» ") + plugin.theme().accent(value);
    }

    private List<String> arenaLines(Player player, ArenaAccess.Profile profile, String model) {
        List<String> lines = new java.util.ArrayList<>();
        lines.add(" ");
        lines.add(section("Oculus"));
        lines.add(sidebarValue("AI model", model));
        lines.add(sidebarValue("PL ver", plugin.getDescription().getVersion()));
        if (profile != null && !profile.email().isEmpty()) {
            lines.add(" ");
            lines.addAll(profileLines(profile));
        }
        lines.addAll(recordingLines(player));
        lines.add(plugin.theme().accentSoft("  oculusai.space"));
        return lines;
    }

    public String arenaSession(UUID player) {
        ArenaAccess.Profile profile = access.profile(player);
        return profile == null ? "" : profile.session();
    }

    public String devModel(UUID player) {
        ArenaAccess.Profile profile = access.profile(player);
        return profile == null ? "" : profile.devModel();
    }

    public boolean devWantsTicks(UUID player) {
        ArenaAccess.Profile profile = access.profile(player);
        return profile != null && profile.devWantsTicks();
    }

    private List<String> recordingLines(Player viewer) {
        DatasetStore datasets = plugin.datasets();
        var crystals = plugin.crystalData();
        boolean aimRecording = datasets.collecting();
        boolean crystalRecording = crystals.collecting();
        if (!aimRecording && !crystalRecording) {
            return List.of();
        }
        String crystalOwn = crystals.entry(viewer.getUniqueId()) == null ? "Not enrolled"
                : Integer.toString(Math.max(0, crystals.recorded(viewer.getUniqueId())));
        if (!aimRecording) {
            return List.of(" ", section("Recording · Crystal"),
                    sidebarValue("Time", recordingTime(crystals.collectingSinceMs())),
                    sidebarValue("Players", Integer.toString(crystals.roster().size())),
                    sidebarValue("You", crystalOwn),
                    sidebarValue("Windows", Integer.toString(crystals.totalRecorded())));
        }

        DatasetStore.RosterEntry own = datasets.entry(viewer.getUniqueId());
        PlayerData ownData = own == null ? null : plugin.data().get(viewer.getUniqueId());
        String aimOwn = own == null ? "Not enrolled"
                : Integer.toString(ownData == null ? 0 : ownData.recordedCount());
        if (crystalRecording) {
            return List.of(" ", section("Recording"),
                    sidebarValue("Aim", datasets.totalRecorded() + " · " + recordingTime(datasets.collectingSinceMs())),
                    sidebarValue("You (Aim)", aimOwn),
                    sidebarValue("Crystal", crystals.totalRecorded() + " · " + recordingTime(crystals.collectingSinceMs())),
                    sidebarValue("You (Crystal)", crystalOwn));
        }
        return List.of(" ", section("Recording"),
                sidebarValue("Time", recordingTime(datasets.collectingSinceMs())),
                sidebarValue("Players", Integer.toString(datasets.roster().size())),
                sidebarValue("You", aimOwn),
                sidebarValue("Windows", Integer.toString(datasets.totalRecorded())));
    }

    private static String recordingTime(long since) {
        long elapsedSeconds = Math.max(0L,
                (System.currentTimeMillis() - since) / 1000L);
        return formatDuration(elapsedSeconds);
    }

    private static String formatDuration(long totalSeconds) {
        long minutes = totalSeconds / 60L;
        long seconds = totalSeconds % 60L;
        return (minutes < 10 ? "0" : "") + minutes + ":" + (seconds < 10 ? "0" : "") + seconds;
    }

}
