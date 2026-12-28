package me.everyone.packetapi;

import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import me.everyone.packetapi.event.ListenerPriority;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.event.PacketListener;
import me.everyone.packetapi.netty.ChannelResolver;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketType;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class NettyPipelineTest {

    static final class FakeInboundPos {
        double x;
        double y;
        double z;

        FakeInboundPos(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    static final class FakeOutboundVelocity {
        int entityId;
        int vx;

        FakeOutboundVelocity(int entityId, int vx) {
            this.entityId = entityId;
            this.vx = vx;
        }
    }

    @Test
    void interceptsInboundInPriorityOrderAndSupportsCancellation() {
        NmsClassResolver resolver = new NmsClassResolver(null);
        resolver.register(PacketType.PLAY_CLIENT_POSITION, FakeInboundPos.class);
        PacketManager manager = new PacketManager(null, resolver, new ChannelResolver());

        List<String> order = new ArrayList<>();
        manager.addListener(new PacketListener() {
            @Override public ListenerPriority priority() { return ListenerPriority.HIGH; }
            @Override public Set<PacketType> types() { return Set.of(PacketType.PLAY_CLIENT_POSITION); }
            @Override public void onPacketReceiving(PacketEvent event) {
                order.add("HIGH");
                if (event.packet().doubles().read(1) < 0.0D) {
                    event.setCancelled(true);
                }
            }
        });
        manager.addListener(new PacketListener() {
            @Override public ListenerPriority priority() { return ListenerPriority.LOWEST; }
            @Override public Set<PacketType> types() { return Set.of(PacketType.PLAY_CLIENT_POSITION); }
            @Override public void onPacketReceiving(PacketEvent event) {
                order.add("LOWEST");
            }
        });

        EmbeddedChannel channel = new EmbeddedChannel();
        assertTrue(manager.injectChannel(null, channel));

        // Allowed packet passes through
        FakeInboundPos ok = new FakeInboundPos(1.0D, 64.0D, 2.0D);
        assertTrue(channel.writeInbound(ok));
        assertSame(ok, channel.readInbound());
        assertEquals(List.of("LOWEST", "HIGH"), order);

        // Cancelled packet is dropped
        FakeInboundPos blocked = new FakeInboundPos(1.0D, -5.0D, 2.0D);
        assertFalse(channel.writeInbound(blocked));
        assertNull(channel.readInbound());

        manager.uninjectChannel(channel);
        assertNull(channel.pipeline().get(manager.handlerName()));
        channel.finishAndReleaseAll();
    }

    @Test
    void interceptsOutboundAndSilentSendBypassesListeners() {
        NmsClassResolver resolver = new NmsClassResolver(null);
        resolver.register(PacketType.PLAY_SERVER_ENTITY_VELOCITY, FakeOutboundVelocity.class);
        PacketManager manager = new PacketManager(null, resolver, new ChannelResolver());

        List<Integer> observed = new ArrayList<>();
        manager.addListener(new PacketListener() {
            @Override public Set<PacketType> types() { return Set.of(PacketType.PLAY_SERVER_ENTITY_VELOCITY); }
            @Override public void onPacketSending(PacketEvent event) {
                observed.add(event.packet().ints().read(0));
                event.packet().ints().write(1, 777);
            }
        });

        EmbeddedChannel channel = new EmbeddedChannel();
        assertTrue(manager.injectChannel(null, channel));

        // Normal outbound write triggers listener and mutates vx -> 777
        FakeOutboundVelocity normal = new FakeOutboundVelocity(10, 100);
        assertTrue(manager.sendRaw(channel, normal, false));
        channel.runPendingTasks();
        FakeOutboundVelocity out1 = channel.readOutbound();
        assertNotNull(out1);
        assertEquals(777, out1.vx);
        assertEquals(List.of(10), observed);

        // Silent outbound write bypasses listener completely
        FakeOutboundVelocity silent = new FakeOutboundVelocity(20, 200);
        assertTrue(manager.sendRaw(channel, silent, true));
        channel.runPendingTasks();
        FakeOutboundVelocity out2 = channel.readOutbound();
        assertNotNull(out2);
        assertEquals(200, out2.vx);
        assertEquals(List.of(10), observed);

        channel.finishAndReleaseAll();
    }
}
