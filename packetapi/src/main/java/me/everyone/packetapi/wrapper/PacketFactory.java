package me.everyone.packetapi.wrapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.NmsPacketFactory;
import me.everyone.packetapi.protocol.PacketType;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.ItemStack;

/**
 * Unified outbound packet builder facade exposed via {@code PacketAPI.get().packets()}.
 * Delegates to low-level {@link NmsPacketFactory} and version-adaptive wrapper builders.
 */
public final class PacketFactory {

    private final NmsClassResolver resolver;
    private final NmsPacketFactory rawFactory;

    public PacketFactory(NmsClassResolver resolver, NmsPacketFactory rawFactory) {
        this.resolver = resolver;
        this.rawFactory = rawFactory;
    }

    public PacketContainer blank(PacketType type) {
        return rawFactory.createBlank(type);
    }

    public PacketContainer spawnEntity(int entityId, UUID uuid, EntityType type, Location pos) {
        return rawFactory.spawnEntity(entityId, uuid, type, pos);
    }

    public PacketContainer destroyEntities(int... entityIds) {
        return rawFactory.destroyEntities(entityIds);
    }

    public PacketContainer entityStatus(int entityId, byte eventId) {
        return rawFactory.entityStatus(entityId, eventId);
    }

    public PacketContainer entityAnimation(int entityId, int action) {
        return rawFactory.entityAnimation(entityId, action);
    }

    public PacketContainer hurtAnimation(int entityId, float yaw) {
        return rawFactory.hurtAnimation(entityId, yaw);
    }

    public PacketContainer relEntityMoveLook(int entityId, short dx, short dy, short dz,
                                             float yaw, float pitch, boolean onGround) {
        return rawFactory.relEntityMoveLook(entityId, dx, dy, dz, yaw, pitch, onGround);
    }

    public PacketContainer entityLook(int entityId, float yaw, float pitch, boolean onGround) {
        return rawFactory.entityLook(entityId, yaw, pitch, onGround);
    }

    public PacketContainer entityHeadRotation(int entityId, float yaw) {
        return rawFactory.entityHeadRotation(entityId, yaw);
    }

    public PacketContainer entityTeleport(int entityId, Location pos, boolean onGround) {
        return EntityTeleportPackets.create(resolver, entityId, pos, onGround);
    }

    public PacketContainer entityMetadata(int entityId, List<EntityDataEntry> entries) {
        return EntityMetadataPackets.create(resolver, entityId, entries);
    }

    public PacketContainer entityMetadata(int entityId, EntityDataEntry... entries) {
        return EntityMetadataPackets.create(resolver, entityId, List.of(entries));
    }

    public PacketContainer entityEquipment(int entityId, Map<EquipmentSlot, ItemStack> equipment) {
        return EntityEquipmentPackets.create(resolver, entityId, equipment);
    }

    public PacketContainer addPlayerInfo(PlayerInfoPackets.ProfileEntry entry) {
        return PlayerInfoPackets.addPlayer(resolver, entry);
    }

    public PacketContainer updatePlayerInfoDisplayName(PlayerInfoPackets.ProfileEntry entry) {
        return PlayerInfoPackets.updateDisplayName(resolver, entry);
    }

    public PacketContainer removePlayerInfo(List<UUID> uuids) {
        return PlayerInfoPackets.removePlayers(resolver, uuids);
    }

    public PacketContainer camera(int entityId) {
        return rawFactory.camera(entityId);
    }

    public PacketContainer setPassengers(int vehicleEntityId, int... passengerIds) {
        return rawFactory.setPassengers(vehicleEntityId, passengerIds);
    }

    public PacketContainer lookAt(double x, double y, double z, boolean eyesAnchor) {
        return rawFactory.lookAt(x, y, z, eyesAnchor);
    }

    public PacketContainer ping(int id) {
        return PingPackets.create(resolver, id);
    }

    public PacketContainer actionBar(String text) {
        return ChatPackets.actionBar(resolver, text);
    }

    public PacketContainer systemChat(String text, boolean overlay) {
        return ChatPackets.systemChat(resolver, text, overlay);
    }
}
