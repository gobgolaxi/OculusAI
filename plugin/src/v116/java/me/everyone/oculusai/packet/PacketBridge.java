package me.everyone.oculusai.packet;

import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.detection.aim.AimGeometry;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.event.ListenerPriority;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.event.PacketListener;
import me.everyone.packetapi.event.PacketListenerAbstract;
import me.everyone.packetapi.protocol.InboundPacketDecoder;
import me.everyone.packetapi.protocol.PacketType;
import org.bukkit.entity.Player;

public final class PacketBridge implements Service {

    private final OculusAI plugin;
    private PacketListener listener;

    public PacketBridge(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        listener = new PacketListenerAbstract(
                ListenerPriority.HIGHEST,
                PacketType.PLAY_CLIENT_ARM_ANIMATION,
                PacketType.PLAY_CLIENT_POSITION,
                PacketType.PLAY_CLIENT_POSITION_LOOK,
                PacketType.PLAY_CLIENT_LOOK,
                PacketType.PLAY_CLIENT_GROUND,
                PacketType.PLAY_CLIENT_USE_ENTITY,
                PacketType.PLAY_CLIENT_ATTACK
        ) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                try {
                    handle(event);
                } catch (Throwable throwable) {
                    plugin.getLogger().log(Level.SEVERE,
                            "Error reading " + event.type(), throwable);
                }
            }
        };
        PacketAPI.get().addListener(listener);
    }

    @Override
    public void disable() {
        if (listener != null && PacketAPI.isInitialized()) {
            PacketAPI.get().removeListener(listener);
            listener = null;
        }
    }

    private void handle(PacketEvent event) {
        Player player = event.player();
        if (player == null) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        if (plugin.punishments().isHeld(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        PacketType type = event.type();

        if (type == PacketType.PLAY_CLIENT_ARM_ANIMATION) {
            data.noteEmptySwing();
            return;
        }

        if (type == PacketType.PLAY_CLIENT_USE_ENTITY || type == PacketType.PLAY_CLIENT_ATTACK) {
            if (event.isCancelled()) {
                return;
            }
            if (InboundPacketDecoder.decodeInteractAction(event.packet())
                    == InboundPacketDecoder.InteractAction.ATTACK) {
                int targetEntityId = InboundPacketDecoder.decodeEntityId(event.packet());
                if (targetEntityId < 0) {
                    return;
                }
                data.crystal().attackArrived(targetEntityId);
                if (!plugin.tracker().playerLike(targetEntityId)) {
                    return;
                }
                if (plugin.checks().onAttack(player, data, targetEntityId)) {
                    event.setCancelled(true);
                } else {
                    data.markAttack(aimError(data, targetEntityId), data.snapshotFallDistance(),
                            data.lastPacketOnGround(), data.snapshotSprinting(), data.snapshotCritBlocked());
                }
            }
            return;
        }

        if (isMovement(type)) {
            if (event.isCancelled()) {
                return;
            }
            if (data.snapshotGliding()) {
                data.clearWindow();
                return;
            }
            Boolean pktGround = event.packet().booleans().readSafely(0);
            boolean onGround = pktGround != null ? pktGround : data.lastPacketOnGround();
            boolean sprinting = data.snapshotSprinting();
            data.notePacketOnGround(onGround);
            data.noteGround(onGround);
            data.noteSprint(sprinting);
            if (type == PacketType.PLAY_CLIENT_POSITION || type == PacketType.PLAY_CLIENT_GROUND) {
                me.everyone.oculusai.detection.crystal.CrystalLook.update(plugin, player, data,
                        data.lastYaw(), data.lastPitch());
                data.addSample(data.lastYaw(), data.lastPitch(),
                        plugin.config().windowTicks(),
                        AimGeometry.of(plugin.tracker(), data.entityId(),
                                data.lastYaw(), data.lastPitch()),
                        onGround, sprinting);
                return;
            }
            Float rawYaw = event.packet().floats().readSafely(0);
            Float rawPitch = event.packet().floats().readSafely(1);
            float yaw = rawYaw != null ? rawYaw : data.lastYaw();
            float pitch = rawPitch != null ? rawPitch : data.lastPitch();
            if (!Float.isFinite(yaw) || !Float.isFinite(pitch)) {
                return;
            }
            me.everyone.oculusai.detection.crystal.CrystalLook.update(plugin, player, data, yaw, pitch);
            data.addSample(yaw, pitch, plugin.config().windowTicks(),
                    AimGeometry.of(plugin.tracker(), data.entityId(), yaw, pitch),
                    onGround, sprinting);
        }
    }

    private double aimError(PlayerData data, int targetEntityId) {
        return AimGeometry.angleTo(plugin.tracker().get(data.entityId()),
                plugin.tracker().get(targetEntityId), data.lastYaw(), data.lastPitch());
    }

    private boolean isMovement(PacketType type) {
        return type == PacketType.PLAY_CLIENT_POSITION
                || type == PacketType.PLAY_CLIENT_POSITION_LOOK
                || type == PacketType.PLAY_CLIENT_LOOK
                || type == PacketType.PLAY_CLIENT_GROUND;
    }
}
