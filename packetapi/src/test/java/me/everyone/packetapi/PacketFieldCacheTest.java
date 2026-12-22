package me.everyone.packetapi;

import java.util.List;
import java.util.UUID;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.PacketType;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PacketFieldCacheTest {

    static class BaseMovePacket {
        @SuppressWarnings("unused")
        private static final int IGNORED_STATIC = 999;
        private double x;
        private double y;
        private double z;
        private boolean onGround;

        BaseMovePacket(double x, double y, double z, boolean onGround) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.onGround = onGround;
        }
    }

    static final class SubPosRotPacket extends BaseMovePacket {
        private float yaw;
        private float pitch;
        private int entityId;
        private UUID uuid;
        private String tag;
        private List<String> entries;

        SubPosRotPacket(double x, double y, double z, float yaw, float pitch, boolean onGround,
                        int entityId, UUID uuid, String tag, List<String> entries) {
            super(x, y, z, onGround);
            this.yaw = yaw;
            this.pitch = pitch;
            this.entityId = entityId;
            this.uuid = uuid;
            this.tag = tag;
            this.entries = entries;
        }
    }

    @Test
    void readsAndWritesSubclassAndSuperclassFieldsByType() {
        UUID id = UUID.randomUUID();
        SubPosRotPacket raw = new SubPosRotPacket(1.5D, 64.0D, -3.25D, 90.0F, -15.0F, true,
                42, id, "move", List.of("a", "b"));
        PacketContainer container = new PacketContainer(PacketType.PLAY_CLIENT_POSITION_LOOK, raw);

        assertEquals(3, container.doubles().size());
        assertEquals(1.5D, container.doubles().read(0));
        assertEquals(64.0D, container.doubles().read(1));
        assertEquals(-3.25D, container.doubles().read(2));

        assertEquals(2, container.floats().size());
        assertEquals(90.0F, container.floats().read(0));
        assertEquals(-15.0F, container.floats().read(1));

        assertEquals(1, container.ints().size());
        assertEquals(42, container.ints().read(0));

        assertEquals(Boolean.TRUE, container.booleans().read(0));
        assertEquals(id, container.uuids().read(0));
        assertEquals("move", container.strings().read(0));
        assertEquals(List.of("a", "b"), container.lists().read(0));

        container.doubles().write(1, 70.5D);
        container.booleans().write(0, false);
        assertEquals(70.5D, container.doubles().read(1));
        assertEquals(Boolean.FALSE, container.booleans().read(0));

        // Out-of-bounds safe reads/writes must not throw
        assertNull(container.doubles().readSafely(99));
        assertDoesNotThrow(() -> container.ints().writeSafely(99, 123));
    }
}
