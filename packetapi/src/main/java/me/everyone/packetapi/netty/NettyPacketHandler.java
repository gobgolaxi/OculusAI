package me.everyone.packetapi.netty;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.metrics.PacketMetrics;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketDirection;
import me.everyone.packetapi.protocol.PacketType;
import org.bukkit.entity.Player;

/**
 * Netty {@link ChannelDuplexHandler} injected ahead of Minecraft's {@code packet_handler}.
 * Uses an O(1) listener predicate to avoid allocating {@link PacketContainer} or {@link PacketEvent}
 * for packet types that have no registered listeners.
 */
public final class NettyPacketHandler extends ChannelDuplexHandler {

    private static final Object NO_BUNDLE_METHOD = new Object();
    private static final Map<Class<?>, Object> BUNDLE_SUBPACKETS_CACHE = new ConcurrentHashMap<>();

    private final Player player;
    private final NmsClassResolver resolver;
    private final Predicate<PacketType> hasListeners;
    private final Consumer<PacketEvent> dispatcher;
    private final PacketMetrics metrics;

    public NettyPacketHandler(
            Player player,
            NmsClassResolver resolver,
            Predicate<PacketType> hasListeners,
            Consumer<PacketEvent> dispatcher,
            PacketMetrics metrics
    ) {
        this.player = player;
        this.resolver = resolver;
        this.hasListeners = hasListeners;
        this.dispatcher = dispatcher;
        this.metrics = metrics;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg == null) {
            super.channelRead(ctx, null);
            return;
        }
        PacketType type = resolver.identify(msg);
        if (type == PacketType.UNKNOWN || !hasListeners.test(type)) {
            if (metrics != null) {
                metrics.recordBypassedUnlistened();
            }
            super.channelRead(ctx, msg);
            return;
        }
        PacketEvent event = new PacketEvent(
                player,
                ctx.channel(),
                PacketDirection.SERVERBOUND,
                new PacketContainer(type, msg),
                System.nanoTime()
        );
        if (metrics != null) {
            metrics.recordInboundDispatched();
            long start = System.nanoTime();
            dispatcher.accept(event);
            metrics.recordDispatchNanos(System.nanoTime() - start);
        } else {
            dispatcher.accept(event);
        }
        if (event.isCancelled()) {
            if (metrics != null) {
                metrics.recordCancelled();
            }
            return;
        }
        super.channelRead(ctx, event.packet().handle());
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        if (msg instanceof SilentPacket silent) {
            if (metrics != null) {
                metrics.recordSilentSent();
            }
            super.write(ctx, silent.handle(), promise);
            return;
        }
        if (msg == null) {
            super.write(ctx, null, promise);
            return;
        }
        PacketType type = resolver.identify(msg);
        if (type == PacketType.UNKNOWN) {
            dispatchBundledSubPackets(ctx, msg);
            if (metrics != null) {
                metrics.recordBypassedUnlistened();
            }
            super.write(ctx, msg, promise);
            return;
        }
        if (!hasListeners.test(type)) {
            if (metrics != null) {
                metrics.recordBypassedUnlistened();
            }
            super.write(ctx, msg, promise);
            return;
        }
        PacketEvent event = new PacketEvent(
                player,
                ctx.channel(),
                PacketDirection.CLIENTBOUND,
                new PacketContainer(type, msg),
                System.nanoTime()
        );
        if (metrics != null) {
            metrics.recordOutboundDispatched();
            long start = System.nanoTime();
            dispatcher.accept(event);
            metrics.recordDispatchNanos(System.nanoTime() - start);
        } else {
            dispatcher.accept(event);
        }
        if (event.isCancelled()) {
            if (metrics != null) {
                metrics.recordCancelled();
            }
            promise.setSuccess();
            return;
        }
        super.write(ctx, event.packet().handle(), promise);
    }

    private void dispatchBundledSubPackets(ChannelHandlerContext ctx, Object msg) {
        Method subPacketsMethod = resolveBundleSubPacketsMethod(msg.getClass());
        if (subPacketsMethod == null) {
            return;
        }
        try {
            Object iterableObj = subPacketsMethod.invoke(msg);
            if (!(iterableObj instanceof Iterable<?> iterable)) {
                return;
            }
            for (Object sub : iterable) {
                if (sub == null) {
                    continue;
                }
                PacketType subType = resolver.identify(sub);
                if (subType == PacketType.UNKNOWN || !hasListeners.test(subType)) {
                    continue;
                }
                PacketEvent event = new PacketEvent(
                        player,
                        ctx.channel(),
                        PacketDirection.CLIENTBOUND,
                        new PacketContainer(subType, sub),
                        System.nanoTime()
                );
                if (metrics != null) {
                    metrics.recordOutboundDispatched();
                    long start = System.nanoTime();
                    dispatcher.accept(event);
                    metrics.recordDispatchNanos(System.nanoTime() - start);
                } else {
                    dispatcher.accept(event);
                }
            }
        } catch (Throwable ignored) {
            // Best-effort unwrap for ClientboundBundlePacket across NMS versions
        }
    }

    private static Method resolveBundleSubPacketsMethod(Class<?> cls) {
        Object cached = BUNDLE_SUBPACKETS_CACHE.get(cls);
        if (cached != null) {
            return cached == NO_BUNDLE_METHOD ? null : (Method) cached;
        }
        Method found = null;
        String name = cls.getName();
        if (name.contains("Bundle")) {
            for (Method m : cls.getMethods()) {
                if (m.getParameterCount() == 0 && Iterable.class.isAssignableFrom(m.getReturnType())) {
                    m.setAccessible(true);
                    found = m;
                    break;
                }
            }
        }
        BUNDLE_SUBPACKETS_CACHE.put(cls, found != null ? found : NO_BUNDLE_METHOD);
        return found;
    }
}
