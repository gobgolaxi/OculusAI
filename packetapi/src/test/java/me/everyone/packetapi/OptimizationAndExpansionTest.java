package me.everyone.packetapi;

import io.netty.channel.embedded.EmbeddedChannel;
import me.everyone.packetapi.event.ListenerPriority;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.event.PacketListenerAbstract;
import me.everyone.packetapi.netty.ChannelResolver;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketType;
import me.everyone.packetapi.wrapper.PingPackets;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class OptimizationAndExpansionTest {

    static final class PrimitivePacket {
        int i = 42;
        double d = 3.25D;
        float f = 1.5F;
        boolean b = true;
        byte by = 7;
        short s = 1234;
        long l = 999_999_999L;
    }

    static final class ModernPingPacket {
        final int id;
        ModernPingPacket(int id) { this.id = id; }
    }

    static final class LegacyTransactionPacket {
        final int windowId;
        final short actionNumber;
        final boolean accepted;
        LegacyTransactionPacket(int windowId, short actionNumber, boolean accepted) {
            this.windowId = windowId;
            this.actionNumber = actionNumber;
            this.accepted = accepted;
        }
    }

    @Test
    void zeroAllocPrimitiveReadsAndFallbacksWork() {
        PacketContainer c = new PacketContainer(PacketType.PLAY_CLIENT_POSITION, new PrimitivePacket());
        assertEquals(42, c.readInt(0, -1));
        assertEquals(-1, c.readInt(5, -1));
        assertEquals(3.25D, c.readDouble(0, 0.0D), 1E-12);
        assertEquals(1.5F, c.readFloat(0, 0.0F), 1E-6);
        assertTrue(c.readBoolean(0, false));
        assertEquals((byte) 7, c.readByte(0, (byte) 0));
        assertEquals((short) 1234, c.readShort(0, (short) 0));
        assertEquals(999_999_999L, c.readLong(0, 0L));
    }

    @Test
    void unlistenedPacketTypesBypassDispatchAndTrackMetrics() {
        NmsClassResolver resolver = new NmsClassResolver(null);
        resolver.register(PacketType.PLAY_CLIENT_POSITION, PrimitivePacket.class);
        resolver.register(PacketType.PLAY_SERVER_PING, ModernPingPacket.class);

        PacketManager manager = new PacketManager(null, resolver, new ChannelResolver());
        manager.addListener(new PacketListenerAbstract(ListenerPriority.NORMAL, PacketType.PLAY_CLIENT_POSITION) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                event.setCancelled(true);
            }
        });

        assertTrue(manager.hasListeners(PacketType.PLAY_CLIENT_POSITION));
        assertFalse(manager.hasListeners(PacketType.PLAY_SERVER_PING));

        EmbeddedChannel ch = new EmbeddedChannel();
        assertTrue(manager.injectChannel(null, ch));

        // Inbound listened packet -> dispatched & cancelled
        assertFalse(ch.writeInbound(new PrimitivePacket()));
        assertEquals(1L, manager.metrics().inboundDispatched());
        assertEquals(1L, manager.metrics().cancelled());

        // Outbound unlistened packet -> bypassed without dispatch
        ModernPingPacket ping = new ModernPingPacket(77);
        assertTrue(manager.sendRaw(ch, ping, false));
        ch.runPendingTasks();
        assertSame(ping, ch.readOutbound());
        assertEquals(0L, manager.metrics().outboundDispatched());
        assertEquals(1L, manager.metrics().bypassedUnlistened());

        // Silent send increments silentSent
        assertTrue(manager.sendRaw(ch, ping, true));
        ch.runPendingTasks();
        assertSame(ping, ch.readOutbound());
        assertEquals(1L, manager.metrics().silentSent());

        ch.finishAndReleaseAll();
    }

    @Test
    void pingPacketsSupportBothModernAndLegacy116Constructors() {
        NmsClassResolver modern = new NmsClassResolver(null);
        modern.register(PacketType.PLAY_SERVER_PING, ModernPingPacket.class);
        PacketContainer p1 = PingPackets.create(modern, 512);
        assertEquals(512, p1.readInt(0, -1));

        NmsClassResolver legacy = new NmsClassResolver(null);
        legacy.register(PacketType.PLAY_SERVER_PING, LegacyTransactionPacket.class);
        PacketContainer p2 = PingPackets.create(legacy, 321);
        assertEquals((short) 321, p2.readShort(0, (short) -1));
    }
}
