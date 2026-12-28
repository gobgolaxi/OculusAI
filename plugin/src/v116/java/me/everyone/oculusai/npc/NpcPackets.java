package me.everyone.oculusai.npc;

import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.PacketManager;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.PacketType;
import me.everyone.packetapi.wrapper.EntityDataEntry;
import me.everyone.packetapi.wrapper.EquipmentSlot;
import me.everyone.packetapi.wrapper.GameModeType;
import me.everyone.packetapi.wrapper.PlayerInfoPackets;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class NpcPackets implements NpcProtocol {

    private static final int NPC_TAB_ORDER = 0;

    @Override
    public void spawn(Player viewer, Npc npc, String tabName) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        PlayerInfoPackets.ProfileEntry entry = withTabName(npc.profile(), tabName);
        send(api, viewer, api.packets().addPlayerInfo(entry));

        if (api.resolver().isSupported(PacketType.PLAY_SERVER_NAMED_ENTITY_SPAWN)) {
            PacketContainer spawn = api.packets().blank(PacketType.PLAY_SERVER_NAMED_ENTITY_SPAWN);
            spawn.ints().writeSafely(0, npc.entityId());
            spawn.uuids().writeSafely(0, npc.uuid());
            spawn.doubles().writeSafely(0, npc.x()).writeSafely(1, npc.y()).writeSafely(2, npc.z());
            spawn.bytes().writeSafely(0, angle(npc.yaw())).writeSafely(1, angle(npc.pitch()));
            send(api, viewer, spawn);
        } else {
            Location loc = new Location(null, npc.x(), npc.y(), npc.z(), npc.yaw(), npc.pitch());
            send(api, viewer, api.packets().spawnEntity(npc.entityId(), npc.uuid(), EntityType.PLAYER, loc));
        }

        send(api, viewer, api.packets().entityMetadata(
                npc.entityId(), List.of(EntityDataEntry.ofByte(16, (byte) 0x7F))));
        look(viewer, npc);
    }

    @Override
    public void tabName(Player viewer, Npc npc, String tabName) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().updatePlayerInfoDisplayName(withTabName(npc.profile(), tabName)));
    }

    @Override
    public void despawn(Player viewer, Npc npc) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().destroyEntities(npc.entityId()));
        send(api, viewer, api.packets().removePlayerInfo(List.of(npc.uuid())));
    }

    @Override
    public void hurt(Player viewer, Npc npc) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().entityStatus(npc.entityId(), (byte) 2));
        send(api, viewer, api.packets().hurtAnimation(npc.entityId(), 0.0F));
    }

    @Override
    public void death(Player viewer, Npc npc) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().entityStatus(npc.entityId(), (byte) 3));
    }

    @Override
    public void move(Player viewer, Npc npc, double dx, double dy, double dz) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().relEntityMoveLook(
                npc.entityId(), delta(dx), delta(dy), delta(dz), npc.yaw(), npc.pitch(), !npc.airborne()));
    }

    @Override
    public void teleport(Player viewer, Npc npc) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().entityTeleport(
                npc.entityId(), npc.location(), !npc.airborne()));
    }

    @Override
    public void look(Player viewer, Npc npc) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().entityHeadRotation(npc.entityId(), npc.yaw()));
        send(api, viewer, api.packets().entityLook(npc.entityId(), npc.yaw(), npc.pitch(), !npc.airborne()));
    }

    @Override
    public void swing(Player viewer, Npc npc) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().entityAnimation(npc.entityId(), 0));
    }

    @Override
    public void equip(Player viewer, Npc npc) {
        if (!PacketAPI.isInitialized()) return;
        PacketManager api = PacketAPI.get();
        send(api, viewer, api.packets().entityEquipment(
                npc.entityId(), Map.of(EquipmentSlot.MAINHAND, new ItemStack(Material.NETHERITE_SWORD))));
    }

    private static PlayerInfoPackets.ProfileEntry withTabName(PlayerInfoPackets.ProfileEntry base, String tabName) {
        return new PlayerInfoPackets.ProfileEntry(
                base.uuid(), base.name(), base.skinTexture(), base.skinSignature(),
                GameModeType.SURVIVAL, 0, true, tabName, NPC_TAB_ORDER);
    }

    private static byte angle(float degrees) {
        return (byte) (degrees * 256.0F / 360.0F);
    }

    private static short delta(double blocks) {
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, Math.round(blocks * 4096.0D)));
    }

    private static void send(PacketManager api, Player viewer, PacketContainer packet) {
        try {
            api.sendPacketSilently(viewer, packet);
        } catch (Throwable failure) {
            Bukkit.getLogger().log(Level.FINE, "NPC packet send failed", failure);
        }
    }
}
