package me.everyone.packetapi;

import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.InboundPacketDecoder;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.NmsPacketFactory;
import me.everyone.packetapi.protocol.PacketAllocator;
import me.everyone.packetapi.protocol.PacketType;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PacketFactoryAndDecoderTest {

    enum LegacyUseEnum { INTERACT, ATTACK, INTERACT_AT }

    static final class LegacyUseEntityPacket {
        final int entityId;
        final LegacyUseEnum action;

        LegacyUseEntityPacket(int entityId, LegacyUseEnum action) {
            this.entityId = entityId;
            this.action = action;
        }
    }

    enum ModernActionType { INTERACT, ATTACK, INTERACT_AT }

    interface ModernAction {
        ModernActionType getType();
    }

    static final class ModernInteractPacket {
        final int entityId;
        final ModernAction action;

        ModernInteractPacket(int entityId, ModernAction action) {
            this.entityId = entityId;
            this.action = action;
        }
    }

    static final class NoArglessPacket {
        final int entityId;
        final byte status;

        NoArglessPacket(int entityId, byte status) {
            this.entityId = entityId;
            this.status = status;
        }
    }

    @Test
    void decodesInteractActionsAcross116And121And262() {
        PacketContainer legacyAttack = new PacketContainer(
                PacketType.PLAY_CLIENT_USE_ENTITY,
                new LegacyUseEntityPacket(7, LegacyUseEnum.ATTACK));
        assertEquals(7, InboundPacketDecoder.decodeEntityId(legacyAttack));
        assertEquals(InboundPacketDecoder.InteractAction.ATTACK,
                InboundPacketDecoder.decodeInteractAction(legacyAttack));

        PacketContainer modernInteract = new PacketContainer(
                PacketType.PLAY_CLIENT_USE_ENTITY,
                new ModernInteractPacket(9, () -> ModernActionType.INTERACT_AT));
        assertEquals(9, InboundPacketDecoder.decodeEntityId(modernInteract));
        assertEquals(InboundPacketDecoder.InteractAction.INTERACT_AT,
                InboundPacketDecoder.decodeInteractAction(modernInteract));

        PacketContainer dedicatedAttack = new PacketContainer(
                PacketType.PLAY_CLIENT_ATTACK,
                new LegacyUseEntityPacket(11, LegacyUseEnum.INTERACT));
        assertEquals(11, InboundPacketDecoder.decodeEntityId(dedicatedAttack));
        assertEquals(InboundPacketDecoder.InteractAction.ATTACK,
                InboundPacketDecoder.decodeInteractAction(dedicatedAttack));
    }

    @Test
    void allocatesPacketWithoutDefaultConstructorAndBuildsEntityStatus() {
        NoArglessPacket allocated = PacketAllocator.allocate(NoArglessPacket.class);
        assertNotNull(allocated);

        NmsClassResolver resolver = new NmsClassResolver(null);
        resolver.register(PacketType.PLAY_SERVER_ENTITY_STATUS, NoArglessPacket.class);
        NmsPacketFactory factory = new NmsPacketFactory(resolver);

        PacketContainer status = factory.entityStatus(55, (byte) 4);
        assertEquals(55, status.ints().read(0));
        assertEquals((byte) 4, status.bytes().read(0));
    }
}
