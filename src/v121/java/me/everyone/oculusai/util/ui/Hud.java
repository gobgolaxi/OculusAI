package me.everyone.oculusai.util.ui;

import me.everyone.oculusai.protocol.SpawnEntityPackets;
import me.everyone.oculusai.util.core.Platform;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.wrappers.WrappedChatComponent;
import com.comphenix.protocol.wrappers.WrappedDataValue;
import com.comphenix.protocol.wrappers.WrappedDataWatcher;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.player.EntityTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

public final class Hud implements Service {
    private static final int DISPLAY_UPDATE_TICKS = 2;
    private static final int REMOUNT_TICKS = 20;
    private static final int ALWAYS_PROB_SYNC_TICKS = 10;
    private static final String ALWAYS_PROB_STATE = "alwaysprob.state";

    private record Watch(UUID target, UUID world, long expiresAt, List<Line> holograms,
                         boolean compact, boolean permanent) {
    }

    private static final class Line {
        private final int entityId;
        private final UUID uuid;
        private String sentText;
        private float sentHeight;

        private Line(int entityId, UUID uuid) {
            this.entityId = entityId;
            this.uuid = uuid;
        }

        int entityId() { return entityId; }
        UUID uuid() { return uuid; }
    }

    private static final AtomicInteger NEXT_ENTITY_ID = new AtomicInteger(2_000_000);

    private static final int IDX_TRANSLATION;
    private static final int IDX_BILLBOARD;
    private static final int IDX_TEXT;
    private static final int IDX_LINE_WIDTH;
    private static final int IDX_BACKGROUND;
    private static final int IDX_TEXT_OPACITY;
    private static final int IDX_STYLE_FLAGS;

    private static final int UNRESOLVED = -1;

    private static final WrappedDataWatcher.Serializer TRANSLATION_SERIALIZER;

    static {
        Class<?> displayClass = null;
        Class<?> textDisplayClass = null;
        try {
            displayClass = Class.forName("net.minecraft.world.entity.Display");
            textDisplayClass = Class.forName("net.minecraft.world.entity.Display$TextDisplay");
        } catch (ReflectiveOperationException | LinkageError e) {
            Logger.getLogger("OculusAI").log(Level.SEVERE,
                    "Could not load the server's Display/TextDisplay NMS classes; holograms are disabled on this server build.", e);
        }
        dumpAccessors("Display", displayClass);
        dumpAccessors("Display.TextDisplay", textDisplayClass);
        IDX_TRANSLATION = accessorIdByFragment(displayClass, "TRANSLATION");
        IDX_BILLBOARD = accessorId(displayClass, "DATA_BILLBOARD_RENDER_CONSTRAINTS_ID");
        IDX_TEXT = accessorId(textDisplayClass, "DATA_TEXT_ID");
        IDX_LINE_WIDTH = accessorId(textDisplayClass, "DATA_LINE_WIDTH_ID");
        IDX_BACKGROUND = accessorId(textDisplayClass, "DATA_BACKGROUND_COLOR_ID");
        IDX_TEXT_OPACITY = accessorId(textDisplayClass, "DATA_TEXT_OPACITY_ID");
        IDX_STYLE_FLAGS = accessorId(textDisplayClass, "DATA_STYLE_FLAGS_ID");
        TRANSLATION_SERIALIZER = resolveTranslationSerializer();
    }

    private static WrappedDataWatcher.Serializer resolveTranslationSerializer() {
        for (String className : new String[]{"org.joml.Vector3fc", "org.joml.Vector3f"}) {
            try {
                WrappedDataWatcher.Serializer serializer = WrappedDataWatcher.Registry.get(Class.forName(className));
                if (serializer != null) {
                    return serializer;
                }
            } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
            }
        }
        java.util.logging.Logger.getLogger("OculusAI").log(Level.SEVERE,
                "ProtocolLib has no registered serializer for org.joml.Vector3f/Vector3fc on this server build; "
                        + "hologram lines will stack without vertical offset instead of crashing the client.");
        return null;
    }

    private static final String ACCESSOR_CLASS_NAME = "net.minecraft.network.syncher.EntityDataAccessor";

    private static void dumpAccessors(String label, Class<?> owner) {
        if (owner == null) {
            return;
        }
        StringBuilder builder = new StringBuilder("OculusAI: " + label + " EntityDataAccessor fields on this server build:");
        for (Field field : owner.getDeclaredFields()) {
            if (!ACCESSOR_CLASS_NAME.equals(field.getType().getName())) {
                continue;
            }
            field.setAccessible(true);
            try {
                Object accessor = field.get(null);
                int id = accessorObjectId(accessor);
                builder.append("\n  [").append(id).append("] ").append(field.getName())
                        .append(" -> ").append(field.getGenericType());
            } catch (ReflectiveOperationException e) {
                builder.append("\n  ").append(field.getName()).append(" -> <unreadable: ").append(e).append(">");
            }
        }
        java.util.logging.Logger.getLogger("OculusAI").log(Level.INFO, builder.toString());
    }

    private static int accessorId(Class<?> owner, String fieldName) {
        if (owner == null) {
            return UNRESOLVED;
        }
        try {
            Field field = owner.getDeclaredField(fieldName);
            field.setAccessible(true);
            return accessorObjectId(field.get(null));
        } catch (ReflectiveOperationException | LinkageError e) {
            java.util.logging.Logger.getLogger("OculusAI").log(Level.SEVERE,
                    "Could not resolve metadata index for " + owner.getSimpleName() + "." + fieldName
                            + " on this server build; that hologram field will be omitted instead of using a guessed index.", e);
            return UNRESOLVED;
        }
    }

    private static int accessorIdByFragment(Class<?> owner, String nameFragment) {
        if (owner == null) {
            return UNRESOLVED;
        }
        String needle = nameFragment.toUpperCase(Locale.ROOT);
        Field match = null;
        List<String> candidates = new ArrayList<>();
        for (Field field : owner.getDeclaredFields()) {
            if (!ACCESSOR_CLASS_NAME.equals(field.getType().getName())) {
                continue;
            }
            if (field.getName().toUpperCase(Locale.ROOT).contains(needle)) {
                candidates.add(field.getName());
                match = field;
            }
        }
        if (candidates.size() != 1) {
            java.util.logging.Logger.getLogger("OculusAI").log(Level.SEVERE,
                    "Expected exactly one EntityDataAccessor field on " + owner.getSimpleName()
                            + " containing \"" + nameFragment + "\", found " + candidates
                            + "; that hologram field will be omitted instead of using an ambiguous index.");
            return UNRESOLVED;
        }
        try {
            match.setAccessible(true);
            return accessorObjectId(match.get(null));
        } catch (ReflectiveOperationException | LinkageError e) {
            java.util.logging.Logger.getLogger("OculusAI").log(Level.SEVERE,
                    "Could not read resolved field " + owner.getSimpleName() + "." + match.getName()
                            + " on this server build; that hologram field will be omitted instead of using a guessed index.", e);
            return UNRESOLVED;
        }
    }

    private static int accessorObjectId(Object accessor) throws ReflectiveOperationException {
        try {
            return (int) accessor.getClass().getMethod("id").invoke(accessor);
        } catch (NoSuchMethodException ignored) {
            return (int) accessor.getClass().getMethod("getId").invoke(accessor);
        }
    }

    private static final byte BILLBOARD_CENTER = 3;

    private static final double PASSENGER_ATTACH_HEIGHT = 1.8D;

    private static final long SIGHT_MAX_AGE_MS = 1_000L;

    private final OculusAI plugin;
    private final ProtocolManager protocolManager = ProtocolLibrary.getProtocolManager();
    private final Map<UUID, Map<UUID, Watch>> watching = new ConcurrentHashMap<>();
    private final Set<UUID> activeActionBars = ConcurrentHashMap.newKeySet();
    private final Set<UUID> alwaysProbDisabled = ConcurrentHashMap.newKeySet();
    private final Set<UUID> alwaysProbViewers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Platform.Cancellable> passes = new ConcurrentHashMap<>();
    private final Map<UUID, Long> remountedAt = new ConcurrentHashMap<>();
    private TickLoop.Handle task;
    private int ticks;
    private int remountTicks;
    private boolean mountPacketUnsupported;
    private boolean mountFallbackBroken;

    public Hud(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        ticks = 0;
        remountTicks = 0;
        loadAlwaysProb();
        task = plugin.ticks().every(1L, DISPLAY_UPDATE_TICKS, this::tick);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        passes.values().forEach(Platform.Cancellable::cancel);
        passes.clear();
        remountedAt.clear();
        for (Map.Entry<UUID, Map<UUID, Watch>> entry : watching.entrySet()) {
            Player watcher = plugin.getServer().getPlayer(entry.getKey());
            if (watcher != null) {
                for (Watch watch : entry.getValue().values()) {
                    destroyHolograms(watcher, watch);
                }
            }
        }
        watching.clear();
        activeActionBars.clear();
        alwaysProbViewers.clear();
        alwaysProbDisabled.clear();
    }

    private void loadAlwaysProb() {
        alwaysProbViewers.clear();
        alwaysProbDisabled.clear();
        Path state = plugin.getDataFolder().toPath().resolve(ALWAYS_PROB_STATE);
        if (!Files.isRegularFile(state)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(state, StandardCharsets.UTF_8)) {
                String value = line.trim();
                if (value.isEmpty()) {
                    continue;
                }
                try {
                    if (value.startsWith("-")) {
                        alwaysProbDisabled.add(UUID.fromString(value.substring(1)));
                    } else {
                        alwaysProbViewers.add(UUID.fromString(value));
                    }
                } catch (IllegalArgumentException notAViewer) {
                }
            }
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not read " + state + "; AlwaysProb starts off", failure);
        }
    }

    private void saveAlwaysProb() {
        Path state = plugin.getDataFolder().toPath().resolve(ALWAYS_PROB_STATE);
        try {
            Files.createDirectories(state.getParent());
            StringBuilder out = new StringBuilder();
            for (UUID viewer : alwaysProbViewers) {
                out.append(viewer).append('\n');
            }
            for (UUID viewer : alwaysProbDisabled) {
                out.append('-').append(viewer).append('\n');
            }
            Files.writeString(state, out.toString(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not save AlwaysProb to " + state, failure);
        }
    }

    public boolean supportsAlwaysProb() {
        return true;
    }

    public void watch(Player watcher, PlayerData target) {
        watch(watcher, target, plugin.hudConfig().hologramCompact(), false);
    }

    public boolean toggleWatch(Player watcher, PlayerData target) {
        Map<UUID, Watch> watches = watching.get(watcher.getUniqueId());
        if (watches != null) {
            Watch existing = watches.get(target.uuid());
            if (existing != null && !existing.permanent()) {
                watches.remove(target.uuid());
                destroyHolograms(watcher, existing);
                if (watches.isEmpty()) {
                    watching.remove(watcher.getUniqueId());
                    stopPass(watcher.getUniqueId());
                    clearActionBar(watcher);
                }
                return false;
            }
        }
        watch(watcher, target, plugin.hudConfig().hologramCompact(), false);
        return true;
    }

    public boolean enableAlwaysProb(Player viewer) {
        if (!canUseAlwaysProb(viewer)) {
            return false;
        }
        alwaysProbDisabled.remove(viewer.getUniqueId());
        alwaysProbViewers.add(viewer.getUniqueId());
        saveAlwaysProb();
        syncAlwaysProb(viewer);
        return true;
    }

    public void disableAlwaysProb(Player viewer) {
        alwaysProbViewers.remove(viewer.getUniqueId());
        alwaysProbDisabled.add(viewer.getUniqueId());
        saveAlwaysProb();
        Map<UUID, Watch> watches = watching.get(viewer.getUniqueId());
        if (watches == null) {
            return;
        }
        watches.entrySet().removeIf(entry -> {
            Watch watch = entry.getValue();
            if (!watch.permanent()) {
                return false;
            }
            destroyHolograms(viewer, watch);
            return true;
        });
        if (watches.isEmpty()) {
            watching.remove(viewer.getUniqueId());
        }
    }

    private boolean canUseAlwaysProb(Player viewer) {
        return viewer.hasPermission("oculusai.admin") || viewer.hasPermission("oculusai.alwaysprob");
    }

    private boolean wantsAlwaysProb(Player viewer) {
        UUID id = viewer.getUniqueId();
        return canUseAlwaysProb(viewer) && !alwaysProbDisabled.contains(id)
                && (alwaysProbViewers.contains(id) || viewer.hasPermission("oculusai.admin"));
    }

    public boolean isAlwaysProb(UUID id) {
        Player viewer = plugin.getServer().getPlayer(id);
        return viewer != null && wantsAlwaysProb(viewer);
    }

    private void watch(Player watcher, PlayerData target, boolean compact, boolean permanent) {
        watch(watcher, target, compact, permanent, true);
    }

    private void watch(Player watcher, PlayerData target, boolean compact, boolean permanent,
                       boolean mayWaitForTarget) {
        UUID world = worldOf(watcher);
        UUID targetWorld = worldOf(target.player());
        if (folia() && targetWorld == null && mayWaitForTarget && target.player().isOnline()) {
            Player subject = target.player();
            plugin.platform().onEntity(subject, () -> {
                Location at = subject.getLocation();
                if (at.getWorld() != null) {
                    plugin.tracker().track(subject.getEntityId(), at.getX(), at.getY(), at.getZ(),
                            subject.getWidth(), subject.getHeight(), at.getWorld());
                }
                plugin.platform().onEntity(watcher,
                        () -> watch(watcher, target, compact, permanent, false));
            });
            return;
        }
        if (world == null || !world.equals(targetWorld)) {
            return;
        }
        Map<UUID, Watch> watches = watching.computeIfAbsent(watcher.getUniqueId(), ignored -> new ConcurrentHashMap<>());
        Watch previous = watches.get(target.uuid());
        if (previous != null && previous.world().equals(world)
                && previous.compact() == compact && previous.permanent() == permanent) {
            return;
        }
        previous = watches.remove(target.uuid());
        if (previous != null) {
            destroyHolograms(watcher, previous);
        }
        List<Line> holograms = createLines(compact ? 1 : Math.max(1, plugin.hudConfig().hologramLines()));
        Watch watch = new Watch(
                target.uuid(),
                world,
                permanent ? Long.MAX_VALUE : System.currentTimeMillis() + plugin.hudConfig().hologramSeconds() * 1000L,
                holograms,
                compact,
                permanent);
        watches.put(target.uuid(), watch);
        spawnHolograms(watcher, target, watch);
        startPass(watcher.getUniqueId());
    }

    public void stop(Player watcher) {
        stopPass(watcher.getUniqueId());
        Map<UUID, Watch> removed = watching.remove(watcher.getUniqueId());
        if (removed != null) {
            for (Watch watch : removed.values()) {
                destroyHolograms(watcher, watch);
            }
        }
        clearActionBar(watcher);
    }

    private static void clearActionBar(Player watcher) {
        if (watcher != null && watcher.isOnline()) {
            watcher.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(""));
        }
    }

    public boolean isWatching(UUID watcher) {
        Map<UUID, Watch> watches = watching.get(watcher);
        return watches != null && !watches.isEmpty();
    }

    private void tick() {
        long now = System.currentTimeMillis();
        ticks += DISPLAY_UPDATE_TICKS;
        remountTicks += DISPLAY_UPDATE_TICKS;
        boolean remount = remountTicks >= REMOUNT_TICKS;
        if (remount) {
            remountTicks = 0;
        }
        if (ticks >= ALWAYS_PROB_SYNC_TICKS) {
            ticks = 0;
            syncAlwaysProb();
        }
        if (folia()) {
            for (UUID watcher : watching.keySet()) {
                startPass(watcher);
            }
            return;
        }
        if (watching.isEmpty()) return;
        Map<UUID, List<String>> compactLines = new HashMap<>();
        Map<UUID, List<String>> fullLines = new HashMap<>();
        for (var entry : watching.entrySet()) {
            Player watcher = plugin.getServer().getPlayer(entry.getKey());
            if (drawWatcher(watcher, entry.getValue(), now, remount, compactLines, fullLines)) {
                watching.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    private boolean folia() {
        return plugin.platform().folia();
    }

    private boolean drawWatcher(Player watcher, Map<UUID, Watch> watches,
                                long now, boolean remount,
                                Map<UUID, List<String>> compactLines,
                                Map<UUID, List<String>> fullLines) {
        if (watcher == null || !watcher.isOnline()) {
            for (Watch watch : watches.values()) {
                destroyHolograms(watcher, watch);
            }
            return true;
        }

        UUID world = worldOf(watcher);
        for (var watchEntry : watches.entrySet()) {
            Watch watch = watchEntry.getValue();
            PlayerData target = plugin.data().get(watch.target());
            if (target == null
                    || !target.player().isOnline()
                    || world == null
                    || !watch.world().equals(world)
                    || !canKeepWatch(watcher, target.player(), watch.permanent())
                    || (!watch.permanent() && now > watch.expiresAt())) {
                if (watches.remove(watchEntry.getKey(), watch)) destroyHolograms(watcher, watch);
                continue;
            }
            Map<UUID, List<String>> cache = watch.compact() ? compactLines : fullLines;
            List<String> lines = cache == null ? hologramLines(target, watch.compact())
                    : cache.computeIfAbsent(watch.target(), id -> hologramLines(target, watch.compact()));
            updateMetadata(watcher, watch, lines);
            if (remount) {
                sendMount(watcher, target.player(), watch.holograms());
            }
        }

        if (watches.isEmpty()) {
            if (activeActionBars.remove(watcher.getUniqueId())) clearActionBar(watcher);
            return true;
        }

        String overlay = actionBar(watches);
        if (!overlay.isEmpty()) {
            activeActionBars.add(watcher.getUniqueId());
            watcher.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(overlay));
        } else if (activeActionBars.remove(watcher.getUniqueId())) {
            clearActionBar(watcher);
        }
        return false;
    }

    private void startPass(UUID watcherId) {
        if (!folia() || passes.containsKey(watcherId)) {
            return;
        }
        Player watcher = plugin.getServer().getPlayer(watcherId);
        if (watcher == null || !watcher.isOnline()) {
            return;
        }
        passes.put(watcherId, plugin.platform().entityRepeating(watcher, 1L, DISPLAY_UPDATE_TICKS,
                () -> {
                    Map<UUID, Watch> watches = watching.get(watcherId);
                    Player self = plugin.getServer().getPlayer(watcherId);
                    long now = System.currentTimeMillis();
                    long last = remountedAt.getOrDefault(watcherId, 0L);
                    boolean remount = now - last >= REMOUNT_TICKS * 50L;
                    if (remount) {
                        remountedAt.put(watcherId, now);
                    }
                    if (watches == null || watches.isEmpty()
                            || drawWatcher(self, watches, now, remount, null, null)) {
                        watching.remove(watcherId);
                        stopPass(watcherId);
                    }
                }));
    }

    private void stopPass(UUID watcherId) {
        Platform.Cancellable pass = passes.remove(watcherId);
        if (pass != null) {
            pass.cancel();
        }
        remountedAt.remove(watcherId);
    }

    private EntityTracker.Tracked sightOf(Player player) {
        EntityTracker.Tracked sight = plugin.tracker().get(player.getEntityId());
        return sight == null || System.currentTimeMillis() - sight.at() > SIGHT_MAX_AGE_MS
                ? null : sight;
    }

    private UUID worldOf(Player player) {
        if (player == null || !player.isOnline()) {
            return null;
        }
        if (!folia()) {
            return player.getWorld().getUID();
        }
        EntityTracker.Tracked sight = sightOf(player);
        return sight == null ? null : sight.worldId();
    }

    private Location positionOf(Player player) {
        if (player == null || !player.isOnline()) {
            return null;
        }
        if (!folia()) {
            return player.getLocation();
        }
        EntityTracker.Tracked sight = sightOf(player);
        if (sight == null) {
            return null;
        }
        org.bukkit.World world = plugin.getServer().getWorld(sight.worldId());
        return world == null ? null : new Location(world, sight.x(), sight.y(), sight.z());
    }

    private String actionBar(Map<UUID, Watch> watches) {
        List<Watch> temporary = null;
        for (Watch watch : watches.values()) {
            if (!watch.permanent()) {
                if (temporary == null) temporary = new ArrayList<>();
                temporary.add(watch);
            }
        }
        if (temporary == null) {
            return "";
        }
        if (temporary.size() == 1) {
            Watch watch = temporary.get(0);
            PlayerData target = plugin.data().get(watch.target());
            return target == null ? ""
                    : (watch.compact()
                            ? HudFormat.compactActionBarForTarget(plugin, target)
                            : HudFormat.actionBarForTarget(plugin, target));
        }
        List<PlayerData> targets = new ArrayList<>(temporary.size());
        for (Watch watch : temporary) {
            PlayerData target = plugin.data().get(watch.target());
            if (target != null) {
                targets.add(target);
            }
        }
        return HudFormat.multiTargetActionBar(plugin, targets);
    }

    private List<Line> createLines(int count) {
        List<Line> lines = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            lines.add(new Line(NEXT_ENTITY_ID.getAndIncrement(), UUID.randomUUID()));
        }
        return lines;
    }

    private void spawnHolograms(Player watcher, PlayerData target, Watch watch) {
        List<String> lines = hologramLines(target, watch.compact());
        Location base = positionOf(target.player());
        if (base == null) {
            return;
        }
        int count = watch.holograms().size();
        for (int i = 0; i < count; i++) {
            Line line = watch.holograms().get(i);
            send(watcher, spawnPacket(line.entityId(), line.uuid(), base));
            sendLineMetadata(watcher, line, i < lines.size() ? lines.get(i) : "",
                    lineTranslationY(i, count), true);
        }
        sendMount(watcher, target.player(), watch.holograms());
    }

    private void updateMetadata(Player watcher, Watch watch, List<String> lines) {
        int count = watch.holograms().size();
        for (int i = 0; i < count; i++) {
            Line line = watch.holograms().get(i);
            sendLineMetadata(watcher, line, i < lines.size() ? lines.get(i) : "",
                    lineTranslationY(i, count), false);
        }
    }

    private void sendLineMetadata(Player viewer, Line line, String text, float height, boolean force) {
        if (!force && text.equals(line.sentText) && height == line.sentHeight) return;
        send(viewer, metadataPacket(line.entityId(), text, height));
        line.sentText = text;
        line.sentHeight = height;
    }

    private float lineTranslationY(int index, int lineCount) {
        double top = plugin.hudConfig().hologramHeight();
        double step = 0.28D;
        double y = top - PASSENGER_ATTACH_HEIGHT + (lineCount - index - 1) * step;
        return (float) y;
    }

    private void sendMount(Player watcher, Player target, List<Line> holograms) {
        PacketContainer packet = mountPacket(target, holograms);
        if (packet != null) {
            send(watcher, packet);
        }
    }

    private PacketContainer mountPacket(Player vehicle, List<Line> holograms) {
        int[] ids = holograms.stream().mapToInt(Line::entityId).toArray();
        if (!mountPacketUnsupported) {
            try {
                PacketContainer packet = protocolManager.createPacket(PacketType.Play.Server.MOUNT, true);
                packet.getIntegers().write(0, vehicle.getEntityId());
                writePassengers(packet, ids);
                return packet;
            } catch (RuntimeException | LinkageError e) {
                mountPacketUnsupported = true;
                plugin.getLogger().log(Level.WARNING,
                        "ProtocolLib cannot create MOUNT packets on this server build; using a reflective fallback.",
                        e);
            }
        }
        return reflectiveMountPacket(vehicle, ids);
    }

    private PacketContainer reflectiveMountPacket(Player vehicle, int[] ids) {
        if (mountFallbackBroken) {
            return null;
        }
        try {
            Object handle = vehicle.getClass().getMethod("getHandle").invoke(vehicle);
            Class<?> entityClass = Class.forName("net.minecraft.world.entity.Entity");
            Class<?> packetClass = Class.forName(
                    "net.minecraft.network.protocol.game.ClientboundSetPassengersPacket");
            Object nmsPacket = packetClass.getConstructor(entityClass).newInstance(handle);
            PacketContainer packet = new PacketContainer(PacketType.Play.Server.MOUNT, nmsPacket);
            writePassengers(packet, ids);
            return packet;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            mountFallbackBroken = true;
            plugin.getLogger().log(Level.SEVERE,
                    "Could not build the MOUNT packet reflectively; holograms will not follow moving targets.",
                    e);
            return null;
        }
    }

    private void writePassengers(PacketContainer packet, int[] ids) {
        packet.getIntegerArrays().writeSafely(0, ids);
        if (packet.getIntegerArrays().readSafely(0) == null) {
            packet.getIntLists().writeSafely(0, Arrays.stream(ids).boxed().toList());
        }
    }

    private PacketContainer spawnPacket(int entityId, UUID uuid, Location location) {
        return SpawnEntityPackets.create(protocolManager, entityId, uuid, EntityType.TEXT_DISPLAY, location);
    }

    private PacketContainer metadataPacket(int entityId, String line, float translationY) {
        List<WrappedDataValue> metadata = new ArrayList<>(6);
        if (IDX_TRANSLATION != UNRESOLVED && TRANSLATION_SERIALIZER != null) {
            metadata.add(new WrappedDataValue(IDX_TRANSLATION,
                    TRANSLATION_SERIALIZER, new org.joml.Vector3f(0.0F, translationY, 0.0F)));
        }
        if (IDX_BILLBOARD != UNRESOLVED) {
            metadata.add(new WrappedDataValue(IDX_BILLBOARD,
                    WrappedDataWatcher.Registry.get(Byte.class), BILLBOARD_CENTER));
        }
        if (IDX_TEXT != UNRESOLVED) {
            metadata.add(new WrappedDataValue(IDX_TEXT,
                    WrappedDataWatcher.Registry.getChatComponentSerializer(false),
                    chatComponent(line).getHandle()));
        }
        if (IDX_LINE_WIDTH != UNRESOLVED) {
            // The vanilla 200px limit wraps five model scores onto another line.
            metadata.add(new WrappedDataValue(IDX_LINE_WIDTH,
                    WrappedDataWatcher.Registry.get(Integer.class), 512));
        }
        if (IDX_BACKGROUND != UNRESOLVED) {
            metadata.add(new WrappedDataValue(IDX_BACKGROUND,
                    WrappedDataWatcher.Registry.get(Integer.class), 0x40000000));
        }
        if (IDX_TEXT_OPACITY != UNRESOLVED) {
            metadata.add(new WrappedDataValue(IDX_TEXT_OPACITY,
                    WrappedDataWatcher.Registry.get(Byte.class), (byte) -1));
        }

        PacketContainer packet = protocolManager.createPacket(PacketType.Play.Server.ENTITY_METADATA, true);
        packet.getIntegers().write(0, entityId);
        packet.getDataValueCollectionModifier().write(0, metadata);
        return packet;
    }

    private WrappedChatComponent chatComponent(String line) {
        WrappedChatComponent[] components = WrappedChatComponent.fromChatMessage(line == null ? "" : line);
        if (components.length == 0) {
            return WrappedChatComponent.fromText("");
        }
        return components[0];
    }

    private List<String> hologramLines(PlayerData target, boolean compact) {
        return HudFormat.hologramLines(plugin, target, compact);
    }

    private void syncAlwaysProb() {
        for (Player viewer : plugin.getServer().getOnlinePlayers()) {
            if (wantsAlwaysProb(viewer)) {
                plugin.platform().onEntity(viewer, () -> syncAlwaysProb(viewer));
            }
        }
    }

    public void resyncAlwaysProb(Player viewer) {
        if (viewer == null) {
            return;
        }
        UUID moved = viewer.getUniqueId();
        for (UUID watcherId : watching.keySet()) {
            Player watcher = plugin.getServer().getPlayer(watcherId);
            if (watcher == null) continue;
            plugin.platform().onEntity(watcher, () -> {
                Map<UUID, Watch> watches = watching.get(watcherId);
                if (watches == null) return;
                for (Watch watch : List.copyOf(watches.values())) {
                    if (!watcherId.equals(moved) && !watch.target().equals(moved)) continue;
                    if (!watches.remove(watch.target(), watch)) continue;
                    destroyHolograms(watcher, watch);
                    PlayerData target = plugin.data().get(watch.target());
                    if (target != null && (watch.permanent() || System.currentTimeMillis() < watch.expiresAt())) {
                        watch(watcher, target, watch.compact(), watch.permanent());
                    }
                }
            });
        }
        if (wantsAlwaysProb(viewer)) {
            plugin.platform().onEntity(viewer, () -> syncAlwaysProb(viewer));
        }
    }

    public void resyncAlwaysProb() {
        syncAlwaysProb();
    }

    private void syncAlwaysProb(Player viewer) {
        if (viewer == null || !viewer.isOnline() || !wantsAlwaysProb(viewer)) {
            return;
        }
        Map<UUID, Watch> watches = watching.computeIfAbsent(viewer.getUniqueId(), ignored -> new ConcurrentHashMap<>());
        for (Player target : plugin.getServer().getOnlinePlayers()) {
            if (!isVisibleTo(viewer, target)) {
                continue;
            }
            PlayerData data = plugin.data().get(target);
            if (data != null) {
                watch(viewer, data, true, true);
            }
        }
        watches.entrySet().removeIf(entry -> {
            Watch watch = entry.getValue();
            if (!watch.permanent()) {
                return false;
            }
            Player target = plugin.getServer().getPlayer(entry.getKey());
            if (target != null && watch.world().equals(worldOf(viewer))
                    && isVisibleTo(viewer, target)) {
                return false;
            }
            destroyHolograms(viewer, watch);
            return true;
        });
        if (watches.isEmpty()) {
            watching.remove(viewer.getUniqueId());
        }
    }

    private boolean isVisibleTo(Player viewer, Player target) {
        if (viewer == null || target == null) {
            return false;
        }
        if (!viewer.isOnline() || !target.isOnline()) {
            return false;
        }
        if (viewer.getUniqueId().equals(target.getUniqueId())) {
            return false;
        }
        UUID world = worldOf(viewer);
        if (world == null || !world.equals(worldOf(target))) {
            return false;
        }
        return viewer.canSee(target);
    }

    private boolean canKeepWatch(Player watcher, Player target, boolean permanent) {
        if (watcher == null || target == null) {
            return false;
        }
        if (!watcher.isOnline() || !target.isOnline()) {
            return false;
        }
        if (watcher.getUniqueId().equals(target.getUniqueId())) {
            return !permanent;
        }
        UUID world = worldOf(watcher);
        if (world == null || !world.equals(worldOf(target))) {
            return false;
        }
        return watcher.canSee(target);
    }

    private void destroyHolograms(Player watcher, Watch watch) {
        if (watcher == null) {
            return;
        }
        int[] ids = watch.holograms().stream().mapToInt(Line::entityId).toArray();
        if (ids.length > 0) {
            PacketContainer packet = protocolManager.createPacket(PacketType.Play.Server.ENTITY_DESTROY, true);
            packet.getIntegerArrays().writeSafely(0, ids);
            if (packet.getIntegerArrays().readSafely(0) == null) {
                packet.getIntLists().writeSafely(0, Arrays.stream(ids).boxed().toList());
            }
            send(watcher, packet);
        }
        watcher.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                net.md_5.bungee.api.chat.TextComponent.fromLegacyText(""));
    }

    private void send(Player watcher, PacketContainer packet) {
        protocolManager.sendServerPacket(watcher, packet);
    }

    public void forget(UUID uuid) {
        activeActionBars.remove(uuid);
        stopPass(uuid);
        Map<UUID, Watch> removed = watching.remove(uuid);
        if (removed != null) {
            Player watcher = plugin.getServer().getPlayer(uuid);
            if (watcher != null) {
                for (Watch watch : removed.values()) {
                    destroyHolograms(watcher, watch);
                }
            }
        }

        List<UUID> watchers = new ArrayList<>(watching.keySet());
        for (UUID watcherId : watchers) {
            Map<UUID, Watch> watches = watching.get(watcherId);
            if (watches == null) {
                continue;
            }
            Watch watch = watches.remove(uuid);
            if (watch != null) {
                Player watcher = plugin.getServer().getPlayer(watcherId);
                if (watcher != null) {
                    destroyHolograms(watcher, watch);
                }
            }
            if (watches.isEmpty()) {
                watching.remove(watcherId);
            }
        }
    }
}
