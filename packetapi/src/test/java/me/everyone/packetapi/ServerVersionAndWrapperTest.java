package me.everyone.packetapi;

import java.util.List;
import java.util.UUID;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.NmsPacketFactory;
import me.everyone.packetapi.protocol.PacketType;
import me.everyone.packetapi.protocol.ServerVersion;
import me.everyone.packetapi.wrapper.EntityDataEntry;
import me.everyone.packetapi.wrapper.EntityMetadataPackets;
import me.everyone.packetapi.wrapper.EntityPose;
import me.everyone.packetapi.wrapper.EntityTeleportPackets;
import me.everyone.packetapi.wrapper.PlayerInfoPackets;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ServerVersionAndWrapperTest {

    static final class FakeTeleportPacket {
        int entityId;
        double x;
        double y;
        double z;
        byte yaw;
        byte pitch;
        boolean onGround;
    }

    static final class FakeRemovePlayersPacket {
        final List<UUID> profileIds;

        public FakeRemovePlayersPacket(List<UUID> profileIds) {
            this.profileIds = profileIds;
        }
    }

    static final class FakeMetadataPacket {
        int entityId;
        List<Object> items;
    }

    @Test
    void parsesServerVersionsAndProtocolFeatureFlags() {
        ServerVersion v116 = ServerVersion.parse("1.16.5-R0.1-SNAPSHOT");
        assertEquals(new ServerVersion(1, 16, 5), v116);
        assertFalse(v116.usesModernMetadataAndPlayerInfo());
        assertFalse(v116.usesPositionSyncPacket());
        assertFalse(v116.usesNextGenProtocol());

        ServerVersion v121 = ServerVersion.parse("1.21.11-R0.1-SNAPSHOT");
        assertTrue(v121.usesModernMetadataAndPlayerInfo());
        assertTrue(v121.usesPositionSyncPacket());
        assertFalse(v121.usesNextGenProtocol());

        ServerVersion v262 = ServerVersion.parse("26.2-R0.1-SNAPSHOT");
        assertTrue(v262.usesModernMetadataAndPlayerInfo());
        assertTrue(v262.usesPositionSyncPacket());
        assertTrue(v262.usesNextGenProtocol());
    }

    @Test
    void buildsTeleportRemovePlayersAndMetadataPackets() {
        NmsClassResolver resolver = new NmsClassResolver(null);
        resolver.register(PacketType.PLAY_SERVER_ENTITY_TELEPORT, FakeTeleportPacket.class);
        resolver.register(PacketType.PLAY_SERVER_PLAYER_INFO_REMOVE, FakeRemovePlayersPacket.class);
        resolver.register(PacketType.PLAY_SERVER_ENTITY_METADATA, FakeMetadataPacket.class);

        Location loc = new Location(null, 10.5D, 64.0D, -20.25D, 90.0F, -45.0F);
        PacketContainer tp = EntityTeleportPackets.create(resolver, 123, loc, true);
        assertEquals(123, tp.ints().read(0));
        assertEquals(10.5D, tp.doubles().read(0));
        assertEquals(64.0D, tp.doubles().read(1));
        assertEquals(-20.25D, tp.doubles().read(2));
        assertEquals(NmsPacketFactory.angleByte(90.0F), tp.bytes().read(0));
        assertEquals(NmsPacketFactory.angleByte(-45.0F), tp.bytes().read(1));
        assertEquals(Boolean.TRUE, tp.booleans().read(0));

        UUID u1 = UUID.randomUUID();
        PacketContainer remove = PlayerInfoPackets.removePlayers(resolver, List.of(u1));
        assertEquals(List.of(u1), remove.lists().read(0));

        PacketContainer meta = EntityMetadataPackets.create(
                resolver, 77, List.of(EntityDataEntry.ofPose(6, EntityPose.EMERGING)));
        assertEquals(77, meta.ints().read(0));
        assertNotNull(meta.lists().read(0));
    }
}
