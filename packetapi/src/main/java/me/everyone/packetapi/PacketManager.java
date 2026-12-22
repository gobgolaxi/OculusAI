package me.everyone.packetapi;

import io.netty.channel.Channel;
import io.netty.channel.ChannelPipeline;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import me.everyone.packetapi.backend.ProtocolLibBridge;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.event.PacketListener;
import me.everyone.packetapi.metrics.PacketMetrics;
import me.everyone.packetapi.netty.ChannelResolver;
import me.everyone.packetapi.netty.NettyPacketHandler;
import me.everyone.packetapi.netty.SilentPacket;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.NmsPacketFactory;
import me.everyone.packetapi.protocol.PacketDirection;
import me.everyone.packetapi.protocol.PacketType;
import me.everyone.packetapi.protocol.ServerVersion;
import me.everyone.packetapi.wrapper.PacketFactory;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

/**
 * Main entry point for OculusPacketAPI — manages Netty pipeline injection, priority-ordered
 * packet listener dispatch, and silent/normal packet sending without ProtocolLib.
 */
public final class PacketManager implements Listener {

    private static final String MINECRAFT_HANDLER = "packet_handler";

    private final Plugin plugin;
    private final Logger logger;
    private final String handlerName;
    private final ServerVersion version;
    private final NmsClassResolver resolver;
    private final NmsPacketFactory factory;
    private final PacketFactory packets;
    private final ChannelResolver channelResolver;
    private final PacketMetrics metrics = new PacketMetrics();

    private final List<PacketListener> allListeners = new ArrayList<>();
    private volatile PacketListener[][] dispatchByOrdinal = new PacketListener[PacketType.values().length][];
    private volatile boolean[] activeByOrdinal = new boolean[PacketType.values().length];
    private volatile PacketListener[] wildcardListeners = new PacketListener[0];
    private final Map<UUID, Channel> injectedChannels = new ConcurrentHashMap<>();
    private final ProtocolLibBridge protocolLibBridge;
    private volatile PacketBackend backend = PacketBackend.NATIVE;
    private volatile boolean enabled;

    public PacketManager(Plugin plugin) {
        this(plugin, new NmsClassResolver(), new ChannelResolver());
    }

    public PacketManager(Plugin plugin, NmsClassResolver resolver, ChannelResolver channelResolver) {
        this.plugin = plugin;
        this.logger = plugin != null ? plugin.getLogger() : Logger.getLogger("OculusPacketAPI");
        String suffix = plugin != null ? plugin.getName().toLowerCase(java.util.Locale.ROOT) : "test";
        this.handlerName = "oculus_packet_api_" + suffix;
        this.version = ServerVersion.detect();
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.factory = new NmsPacketFactory(this.resolver);
        this.packets = new PacketFactory(this.resolver, this.factory);
        this.channelResolver = Objects.requireNonNull(channelResolver, "channelResolver");
        this.protocolLibBridge = new ProtocolLibBridge(this.plugin, this.logger, this.resolver, this::dispatch, this.metrics);
    }

    public PacketBackend backend() {
        return backend;
    }

    public boolean isProtocolLibAvailable() {
        return ProtocolLibBridge.isAvailable();
    }

    /**
     * Switches packet interception & transmission backend at runtime between
     * native Netty ({@link PacketBackend#NATIVE}) and ProtocolLib ({@link PacketBackend#PROTOCOLLIB}).
     *
     * @return {@code true} if the requested backend is now active; {@code false} if ProtocolLib
     *         was requested but is unavailable (in which case {@link PacketBackend#NATIVE} remains active).
     */
    public synchronized boolean setBackend(PacketBackend target) {
        PacketBackend wanted = target == null ? PacketBackend.NATIVE : target;
        if (wanted == PacketBackend.PROTOCOLLIB) {
            if (!protocolLibBridge.init()) {
                logger.warning("Requested ProtocolLib backend, but ProtocolLib is not installed/enabled; using native PacketAPI.");
                wanted = PacketBackend.NATIVE;
                if (this.backend == PacketBackend.NATIVE) {
                    return false;
                }
            }
        }
        if (this.backend == wanted) {
            if (wanted == PacketBackend.PROTOCOLLIB && enabled) {
                syncProtocolLibListeners();
            }
            return wanted == target;
        }

        this.backend = wanted;
        if (wanted == PacketBackend.PROTOCOLLIB) {
            for (Channel channel : new ArrayList<>(injectedChannels.values())) {
                uninjectChannel(channel);
            }
            injectedChannels.clear();
            if (enabled) {
                syncProtocolLibListeners();
            }
            logger.info("Packet backend switched to ProtocolLib.");
        } else {
            protocolLibBridge.unregister();
            if (enabled && plugin != null) {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    inject(player);
                }
            }
            logger.info("Packet backend switched to native OculusPacketAPI (Netty).");
        }
        return wanted == target;
    }

    public ServerVersion version() {
        return version;
    }

    public NmsClassResolver resolver() {
        return resolver;
    }

    public NmsPacketFactory factory() {
        return factory;
    }

    public PacketFactory packets() {
        return packets;
    }

    public PacketMetrics metrics() {
        return metrics;
    }

    public Channel getChannel(Player player) {
        if (player == null) {
            return null;
        }
        Channel cached = injectedChannels.get(player.getUniqueId());
        return cached != null ? cached : channelResolver.resolve(player);
    }

    public int injectedCount() {
        return injectedChannels.size();
    }

    public synchronized int listenerCount() {
        return allListeners.size();
    }

    public String apiVersion() {
        return plugin != null ? plugin.getDescription().getVersion() : "1.0.0";
    }

    public int protocolVersion(Player player) {
        if (player != null) {
            try {
                Object res = player.getClass().getMethod("getProtocolVersion").invoke(player);
                if (res instanceof Number n) {
                    return n.intValue();
                }
            } catch (Throwable ignored) {
            }
        }
        return -1;
    }

    public boolean hasListeners(PacketType type) {
        if (type == null || type == PacketType.UNKNOWN) {
            return false;
        }
        return wildcardListeners.length > 0 || activeByOrdinal[type.ordinal()];
    }

    public String handlerName() {
        return handlerName;
    }

    public synchronized void enable() {
        if (enabled) {
            return;
        }
        enabled = true;
        if (plugin != null) {
            plugin.getServer().getPluginManager().registerEvents(this, plugin);
            if (backend == PacketBackend.PROTOCOLLIB) {
                syncProtocolLibListeners();
            } else {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    inject(player);
                }
            }
        }
    }

    public synchronized void disable() {
        if (!enabled) {
            return;
        }
        enabled = false;
        protocolLibBridge.unregister();
        if (plugin != null) {
            HandlerList.unregisterAll(this);
        }
        for (Channel channel : new ArrayList<>(injectedChannels.values())) {
            uninjectChannel(channel);
        }
        injectedChannels.clear();
        removeAllListeners();
    }

    public synchronized void addListener(PacketListener listener) {
        Objects.requireNonNull(listener, "listener");
        if (!allListeners.contains(listener)) {
            allListeners.add(listener);
            rebuildDispatchTable();
        }
    }

    public synchronized void removeListener(PacketListener listener) {
        if (allListeners.remove(listener)) {
            rebuildDispatchTable();
        }
    }

    public synchronized void removeAllListeners() {
        allListeners.clear();
        dispatchByOrdinal = new PacketListener[PacketType.values().length][];
        activeByOrdinal = new boolean[PacketType.values().length];
        wildcardListeners = new PacketListener[0];
    }

    public boolean inject(Player player) {
        if (player == null) {
            return false;
        }
        Channel channel = channelResolver.resolve(player);
        if (channel == null) {
            return false;
        }
        boolean ok = injectChannel(player, channel);
        if (ok) {
            injectedChannels.put(player.getUniqueId(), channel);
        }
        return ok;
    }

    public void uninject(Player player) {
        if (player == null) {
            return;
        }
        Channel channel = injectedChannels.remove(player.getUniqueId());
        if (channel == null) {
            channel = channelResolver.resolve(player);
        }
        uninjectChannel(channel);
    }

    /**
     * Injects the Netty duplex handler into a specific channel (also usable with {@code EmbeddedChannel} in tests).
     */
    public boolean injectChannel(Player player, Channel channel) {
        if (channel == null || !channel.isOpen()) {
            return false;
        }
        ChannelPipeline pipeline = channel.pipeline();
        if (pipeline.get(handlerName) != null) {
            pipeline.remove(handlerName);
        }
        NettyPacketHandler handler = new NettyPacketHandler(
                player, resolver, this::hasListeners, this::dispatch, metrics);
        if (pipeline.get(MINECRAFT_HANDLER) != null) {
            pipeline.addBefore(MINECRAFT_HANDLER, handlerName, handler);
        } else {
            pipeline.addLast(handlerName, handler);
        }
        return true;
    }

    public void uninjectChannel(Channel channel) {
        if (channel == null) {
            return;
        }
        ChannelPipeline pipeline = channel.pipeline();
        if (pipeline.get(handlerName) != null) {
            try {
                pipeline.remove(handlerName);
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Sends a packet to the player through the normal Netty pipeline (triggers outbound listeners).
     */
    public boolean sendPacket(Player player, PacketContainer packet) {
        return sendRaw(player, packet != null ? packet.handle() : null, false);
    }

    /**
     * Sends a packet directly to the player's channel while bypassing this manager's outbound listeners.
     */
    public boolean sendPacketSilently(Player player, PacketContainer packet) {
        return sendRaw(player, packet != null ? packet.handle() : null, true);
    }

    public boolean sendRaw(Player player, Object nmsPacket, boolean silent) {
        if (player == null || nmsPacket == null) {
            return false;
        }
        if (backend == PacketBackend.PROTOCOLLIB && protocolLibBridge.sendPacket(player, nmsPacket, silent)) {
            return true;
        }
        Channel channel = injectedChannels.get(player.getUniqueId());
        if (channel == null) {
            channel = channelResolver.resolve(player);
        }
        return sendRaw(channel, nmsPacket, silent);
    }

    public boolean sendRaw(Channel channel, Object nmsPacket, boolean silent) {
        if (channel == null || !channel.isActive() || nmsPacket == null) {
            return false;
        }
        Object payload = silent ? new SilentPacket(nmsPacket) : nmsPacket;
        if (channel.eventLoop().inEventLoop()) {
            channel.writeAndFlush(payload);
        } else {
            channel.eventLoop().execute(() -> {
                if (channel.isActive()) {
                    channel.writeAndFlush(payload);
                }
            });
        }
        return true;
    }

    public void dispatch(PacketEvent event) {
        PacketListener[] targeted = dispatchByOrdinal[event.type().ordinal()];
        PacketListener[] wildcards = wildcardListeners;
        if ((targeted == null || targeted.length == 0) && wildcards.length == 0) {
            return;
        }
        if (targeted != null) {
            invokeAll(targeted, event);
        }
        if (wildcards.length > 0) {
            invokeAll(wildcards, event);
        }
    }

    private void invokeAll(PacketListener[] listeners, PacketEvent event) {
        boolean receiving = event.direction() == PacketDirection.SERVERBOUND;
        for (PacketListener listener : listeners) {
            try {
                if (receiving) {
                    listener.onPacketReceiving(event);
                } else {
                    listener.onPacketSending(event);
                }
            } catch (Throwable failure) {
                logger.log(Level.WARNING, "PacketListener error on " + event.type(), failure);
            }
        }
    }

    private void rebuildDispatchTable() {
        List<PacketListener> sorted = new ArrayList<>(allListeners);
        sorted.sort(Comparator.comparingInt(l -> l.priority().ordinal()));

        Map<PacketType, List<PacketListener>> byType = new EnumMap<>(PacketType.class);
        List<PacketListener> wild = new ArrayList<>();
        for (PacketListener listener : sorted) {
            Set<PacketType> types = listener.types();
            if (types == null || types.isEmpty()) {
                wild.add(listener);
                continue;
            }
            for (PacketType type : types) {
                if (type != null && type != PacketType.UNKNOWN) {
                    byType.computeIfAbsent(type, k -> new ArrayList<>()).add(listener);
                }
            }
        }

        int count = PacketType.values().length;
        PacketListener[][] table = new PacketListener[count][];
        boolean[] active = new boolean[count];
        for (var entry : byType.entrySet()) {
            int ord = entry.getKey().ordinal();
            PacketListener[] arr = entry.getValue().toArray(PacketListener[]::new);
            table[ord] = arr;
            active[ord] = arr.length > 0;
        }
        this.dispatchByOrdinal = table;
        this.activeByOrdinal = active;
        this.wildcardListeners = wild.toArray(PacketListener[]::new);
        if (enabled && backend == PacketBackend.PROTOCOLLIB) {
            syncProtocolLibListeners();
        }
    }

    private void syncProtocolLibListeners() {
        Set<PacketType> activeTypes = new java.util.HashSet<>();
        if (wildcardListeners.length > 0) {
            for (PacketType pt : PacketType.values()) {
                if (pt != PacketType.UNKNOWN) {
                    activeTypes.add(pt);
                }
            }
        } else {
            PacketType[] values = PacketType.values();
            for (int i = 0; i < values.length; i++) {
                if (activeByOrdinal[i]) {
                    activeTypes.add(values[i]);
                }
            }
        }
        protocolLibBridge.syncListeners(activeTypes);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoin(PlayerJoinEvent event) {
        if (enabled && backend == PacketBackend.NATIVE) {
            inject(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        uninject(event.getPlayer());
    }
}
