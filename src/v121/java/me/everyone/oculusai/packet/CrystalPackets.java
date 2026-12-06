package me.everyone.oculusai.packet;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.events.PacketListener;
import java.util.List;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.EntityType;

public final class CrystalPackets implements Service {

    private final OculusAI plugin;
    private final ProtocolManager protocolManager = ProtocolLibrary.getProtocolManager();
    private PacketListener listener;
    private volatile boolean entityTypeModifierBroken;

    public CrystalPackets(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        listener = new PacketAdapter(plugin, ListenerPriority.MONITOR,
                PacketType.Play.Server.SPAWN_ENTITY, PacketType.Play.Server.ENTITY_DESTROY) {
            @Override
            public void onPacketSending(PacketEvent event) {
                try {
                    handle(event);
                } catch (Throwable throwable) {
                    plugin.getLogger().log(Level.WARNING,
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
        if (event.isCancelled() || event.getPlayer() == null) {
            return;
        }
        PlayerData data = plugin.data().get(event.getPlayer());
        if (data == null) {
            return;
        }
        PacketContainer packet = event.getPacket();
        if (event.getPacketType() == PacketType.Play.Server.SPAWN_ENTITY) {
            Integer id = packet.getIntegers().readSafely(0);
            if (id == null) {
                return;
            }
            boolean crystal = isEndCrystal(packet);
            data.crystal().spawned(id, crystal,
                    packet.getDoubles().read(0), packet.getDoubles().read(1), packet.getDoubles().read(2));
            return;
        }
        List<Integer> ids = packet.getIntLists().readSafely(0);
        if (ids != null) {
            for (int id : ids) {
                data.crystal().destroyed(id);
            }
        }
    }

    private boolean isEndCrystal(PacketContainer packet) {
        if (!entityTypeModifierBroken) {
            try {
                EntityType type = packet.getEntityTypeModifier().readSafely(0);
                if (type != null) {
                    return "END_CRYSTAL".equals(type.name());
                }
            } catch (Throwable ignored) {
                entityTypeModifierBroken = true;
            }
        }
        // Fallback for Paper 1.21.11+ / 26.3 where ProtocolLib's MinecraftKey converter fails
        try {
            int count = packet.getModifier().size();
            for (int i = 0; i < count; i++) {
                Object value = packet.getModifier().readSafely(i);
                if (value == null) {
                    continue;
                }
                String cls = value.getClass().getName();
                if (cls.contains("EntityType") || cls.contains("EntityTypes")) {
                    String text = String.valueOf(value).toLowerCase(java.util.Locale.ROOT);
                    return text.contains("end_crystal");
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
