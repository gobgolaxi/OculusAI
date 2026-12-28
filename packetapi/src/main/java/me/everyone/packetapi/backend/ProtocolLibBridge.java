package me.everyone.packetapi.backend;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.metrics.PacketMetrics;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketDirection;
import me.everyone.packetapi.protocol.PacketType;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

/**
 * Zero-compile-dependency reflective adapter that delegates packet listening and sending
 * to ProtocolLib when {@link me.everyone.packetapi.PacketBackend#PROTOCOLLIB} is selected.
 */
public final class ProtocolLibBridge {

    private final Plugin owner;
    private final Logger logger;
    private final NmsClassResolver resolver;
    private final Consumer<PacketEvent> dispatcher;
    private final PacketMetrics metrics;

    private Object protocolManager;
    private Object registeredListener;
    private Method fromPacketMethod;
    private Method sendServerPacket3;
    private Method sendServerPacket2;
    private Method addPacketListenerMethod;
    private Method removePacketListenerMethod;
    private Method plFromClassMethod;
    private Class<?> plListenerInterface;
    private Class<?> plWhitelistClass;
    private Class<?> plPriorityClass;
    private Class<?> plPacketTypeClass;

    public ProtocolLibBridge(
            Plugin owner,
            Logger logger,
            NmsClassResolver resolver,
            Consumer<PacketEvent> dispatcher,
            PacketMetrics metrics
    ) {
        this.owner = owner;
        this.logger = logger;
        this.resolver = resolver;
        this.dispatcher = dispatcher;
        this.metrics = metrics;
    }

    public static boolean isAvailable() {
        try {
            if (Bukkit.getServer() == null || !Bukkit.getPluginManager().isPluginEnabled("ProtocolLib")) {
                return false;
            }
            Class.forName("com.comphenix.protocol.ProtocolLibrary");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public synchronized boolean init() {
        if (protocolManager != null) {
            return true;
        }
        if (!isAvailable()) {
            return false;
        }
        try {
            Class<?> libClass = Class.forName("com.comphenix.protocol.ProtocolLibrary");
            protocolManager = libClass.getMethod("getProtocolManager").invoke(null);
            if (protocolManager == null) {
                return false;
            }
            plListenerInterface = Class.forName("com.comphenix.protocol.events.PacketListener");
            plWhitelistClass = Class.forName("com.comphenix.protocol.events.ListeningWhitelist");
            plPriorityClass = Class.forName("com.comphenix.protocol.events.ListenerPriority");
            plPacketTypeClass = Class.forName("com.comphenix.protocol.PacketType");
            Class<?> plContainerClass = Class.forName("com.comphenix.protocol.events.PacketContainer");

            fromPacketMethod = plContainerClass.getMethod("fromPacket", Object.class);
            plFromClassMethod = plPacketTypeClass.getMethod("fromClass", Class.class);

            Class<?> pmClass = protocolManager.getClass();
            addPacketListenerMethod = pmClass.getMethod("addPacketListener", plListenerInterface);
            removePacketListenerMethod = pmClass.getMethod("removePacketListener", plListenerInterface);
            try {
                sendServerPacket3 = pmClass.getMethod("sendServerPacket", Player.class, plContainerClass, boolean.class);
            } catch (NoSuchMethodException ignored) {
            }
            try {
                sendServerPacket2 = pmClass.getMethod("sendServerPacket", Player.class, plContainerClass);
            } catch (NoSuchMethodException ignored) {
            }
            return true;
        } catch (Throwable failure) {
            logger.log(Level.WARNING, "Failed to initialize ProtocolLib bridge", failure);
            protocolManager = null;
            return false;
        }
    }

    public synchronized void syncListeners(Collection<PacketType> activeTypes) {
        unregister();
        if (owner == null || !init() || activeTypes == null || activeTypes.isEmpty()) {
            return;
        }
        Set<Object> receiving = new HashSet<>();
        Set<Object> sending = new HashSet<>();
        for (PacketType type : activeTypes) {
            if (type == null || type == PacketType.UNKNOWN) {
                continue;
            }
            Class<?> nmsClass = resolver.nmsClass(type);
            if (nmsClass == null) {
                continue;
            }
            try {
                Object plType = plFromClassMethod.invoke(null, nmsClass);
                if (plType == null) {
                    continue;
                }
                if (type.direction() == PacketDirection.SERVERBOUND) {
                    receiving.add(plType);
                } else {
                    sending.add(plType);
                }
            } catch (Throwable ignored) {
            }
        }
        if (receiving.isEmpty() && sending.isEmpty()) {
            return;
        }
        try {
            Object recvWhitelist = buildWhitelist(receiving);
            Object sendWhitelist = buildWhitelist(sending);
            Object proxy = Proxy.newProxyInstance(
                    plListenerInterface.getClassLoader(),
                    new Class<?>[]{plListenerInterface},
                    (p, method, args) -> switch (method.getName()) {
                        case "getPlugin" -> owner;
                        case "getReceivingWhitelist" -> recvWhitelist;
                        case "getSendingWhitelist" -> sendWhitelist;
                        case "onPacketReceiving" -> {
                            handleProtocolLibEvent(args[0], PacketDirection.SERVERBOUND);
                            yield null;
                        }
                        case "onPacketSending" -> {
                            handleProtocolLibEvent(args[0], PacketDirection.CLIENTBOUND);
                            yield null;
                        }
                        case "toString" -> "OculusPacketAPI-ProtocolLibBridge";
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == args[0];
                        default -> null;
                    }
            );
            addPacketListenerMethod.invoke(protocolManager, proxy);
            registeredListener = proxy;
        } catch (Throwable failure) {
            logger.log(Level.WARNING, "Failed to register ProtocolLib packet listener", failure);
        }
    }

    public synchronized void unregister() {
        if (registeredListener != null && protocolManager != null && removePacketListenerMethod != null) {
            try {
                removePacketListenerMethod.invoke(protocolManager, registeredListener);
            } catch (Throwable ignored) {
            }
        }
        registeredListener = null;
    }

    public boolean sendPacket(Player player, Object nmsHandle, boolean silent) {
        if (player == null || nmsHandle == null || !init()) {
            return false;
        }
        try {
            Object plContainer = fromPacketMethod.invoke(null, nmsHandle);
            if (sendServerPacket3 != null) {
                sendServerPacket3.invoke(protocolManager, player, plContainer, !silent);
            } else if (sendServerPacket2 != null) {
                sendServerPacket2.invoke(protocolManager, player, plContainer);
            } else {
                return false;
            }
            if (silent && metrics != null) {
                metrics.recordSilentSent();
            }
            return true;
        } catch (Throwable failure) {
            logger.log(Level.FINE, "ProtocolLib sendServerPacket failed", failure);
            return false;
        }
    }

    private Object buildWhitelist(Set<Object> plTypes) throws Exception {
        if (plTypes.isEmpty()) {
            return plWhitelistClass.getField("EMPTY_WHITELIST").get(null);
        }
        Object builder = plWhitelistClass.getMethod("newBuilder").invoke(null);
        Object normalPriority = Enum.valueOf(plPriorityClass.asSubclass(Enum.class), "NORMAL");
        builder.getClass().getMethod("priority", plPriorityClass).invoke(builder, normalPriority);
        builder.getClass().getMethod("types", Collection.class).invoke(builder, plTypes);
        return builder.getClass().getMethod("build").invoke(builder);
    }

    private void handleProtocolLibEvent(Object plEvent, PacketDirection direction) {
        if (plEvent == null) {
            return;
        }
        try {
            boolean cancelled = (boolean) plEvent.getClass().getMethod("isCancelled").invoke(plEvent);
            if (cancelled) {
                return;
            }
            Player player = (Player) plEvent.getClass().getMethod("getPlayer").invoke(plEvent);
            Object plPacket = plEvent.getClass().getMethod("getPacket").invoke(plEvent);
            if (player == null || plPacket == null) {
                return;
            }
            Object nmsHandle = plPacket.getClass().getMethod("getHandle").invoke(plPacket);
            if (nmsHandle == null) {
                return;
            }
            PacketType type = resolver.identify(nmsHandle);
            if (type == PacketType.UNKNOWN) {
                return;
            }
            PacketEvent event = new PacketEvent(
                    player,
                    null,
                    direction,
                    new PacketContainer(type, nmsHandle),
                    System.nanoTime()
            );
            if (metrics != null) {
                if (direction == PacketDirection.SERVERBOUND) {
                    metrics.recordInboundDispatched();
                } else {
                    metrics.recordOutboundDispatched();
                }
                long start = System.nanoTime();
                dispatcher.accept(event);
                metrics.recordDispatchNanos(System.nanoTime() - start);
            } else {
                dispatcher.accept(event);
            }
            if (event.isCancelled()) {
                plEvent.getClass().getMethod("setCancelled", boolean.class).invoke(plEvent, true);
                if (metrics != null) {
                    metrics.recordCancelled();
                }
            }
        } catch (Throwable failure) {
            logger.log(Level.WARNING, "ProtocolLibBridge dispatch error", failure);
        }
    }
}
