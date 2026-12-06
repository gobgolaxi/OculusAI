package me.everyone.oculusai.packet;

import me.everyone.oculusai.util.core.Service;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.events.PacketListener;
import java.util.logging.Level;
import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.detection.AimGeometry;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

public final class PacketBridge implements Service {

    private final OculusAI plugin;
    private final ProtocolManager protocolManager = ProtocolLibrary.getProtocolManager();
    private PacketListener listener;

    public PacketBridge(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        List<PacketType> packets = new ArrayList<>(List.of(
                PacketType.Play.Client.ARM_ANIMATION,
                PacketType.Play.Client.POSITION,
                PacketType.Play.Client.POSITION_LOOK,
                PacketType.Play.Client.LOOK,
                PacketType.Play.Client.GROUND));
        packets.addAll(List.of(UseActions.types()));
        listener = new PacketAdapter(plugin, ListenerPriority.HIGHEST, packets.toArray(PacketType[]::new)) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                try {
                    handle(event);
                } catch (Throwable throwable) {
                    plugin.getLogger().log(Level.SEVERE,
                            "Error reading " + event.getPacket().getType(), throwable);
                }
            }
        };
        protocolManager.addPacketListener(listener);
    }

    @Override
    public void disable() {
        if (listener != null) {
            protocolManager.removePacketListener(listener);
            listener = null;
        }
    }

    private void handle(PacketEvent event) {
        Player player = event.getPlayer();
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        if (plugin.punishments().isHeld(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        PacketType type = event.getPacketType();

        if (type == PacketType.Play.Client.ARM_ANIMATION) {
            data.noteEmptySwing();
            return;
        }

        if (UseActions.matches(type)) {
            if (event.isCancelled()) {
                return;
            }
            if ("ATTACK".equals(UseActions.of(event.getPacket()))) {
                int targetEntityId = event.getPacket().getIntegers().read(0);
                data.crystal().attackArrived(targetEntityId);
                if (!plugin.tracker().playerLike(targetEntityId)) {
                    return;
                }
                if (plugin.checks().onAttack(player, data, targetEntityId)) {
                    event.setCancelled(true);
                } else {
                    data.markAttack(aimError(data, targetEntityId), player.getFallDistance(),
                            player.isOnGround(), player.isSprinting(), critBlocked(player));
                }
            }
            return;
        }

        if (isMovement(type)) {
            if (player.isGliding()) {
                data.clearWindow();
                return;
            }
            data.noteGround(player.isOnGround());
            data.noteSprint(player.isSprinting());
            if (type == PacketType.Play.Client.POSITION || type == PacketType.Play.Client.GROUND) {
                me.everyone.oculusai.detection.crystal.CrystalLook.update(plugin, player, data,
                        data.lastYaw(), data.lastPitch());
                data.addSample(data.lastYaw(), data.lastPitch(),
                        plugin.config().windowTicks(),
                        AimGeometry.of(plugin.tracker(), data.entityId(),
                                data.lastYaw(), data.lastPitch()),
                        player.isOnGround(), player.isSprinting());
                return;
            }
            float yaw = event.getPacket().getFloat().readSafely(0) != null
                    ? event.getPacket().getFloat().read(0) : data.lastYaw();
            float pitch = event.getPacket().getFloat().readSafely(1) != null
                    ? event.getPacket().getFloat().read(1) : data.lastPitch();
            me.everyone.oculusai.detection.crystal.CrystalLook.update(plugin, player, data, yaw, pitch);
            data.addSample(yaw, pitch, plugin.config().windowTicks(),
                    AimGeometry.of(plugin.tracker(), data.entityId(), yaw, pitch),
                    player.isOnGround(), player.isSprinting());
        }
    }

    private double aimError(PlayerData data, int targetEntityId) {
        return AimGeometry.angleTo(plugin.tracker().get(data.entityId()),
                plugin.tracker().get(targetEntityId), data.lastYaw(), data.lastPitch());
    }

    private boolean critBlocked(Player player) {
        return player.isInsideVehicle()
                || player.isInWater()
                || player.hasPotionEffect(PotionEffectType.BLINDNESS);
    }

    private boolean isMovement(PacketType type) {
        return type == PacketType.Play.Client.POSITION
                || type == PacketType.Play.Client.POSITION_LOOK
                || type == PacketType.Play.Client.LOOK
                || type == PacketType.Play.Client.GROUND;
    }
}
