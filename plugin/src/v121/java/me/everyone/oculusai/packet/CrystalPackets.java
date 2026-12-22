package me.everyone.oculusai.packet;

import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.event.ListenerPriority;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.event.PacketListener;
import me.everyone.packetapi.event.PacketListenerAbstract;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.PacketType;

public final class CrystalPackets implements Service {

    private final OculusAI plugin;
    private PacketListener listener;

    public CrystalPackets(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        listener = new PacketListenerAbstract(
                ListenerPriority.MONITOR,
                PacketType.PLAY_SERVER_SPAWN_ENTITY,
                PacketType.PLAY_SERVER_ENTITY_DESTROY
        ) {
            @Override
            public void onPacketSending(PacketEvent event) {
                try {
                    handle(event);
                } catch (Throwable throwable) {
                    plugin.getLogger().log(Level.WARNING,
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
        if (event.isCancelled() || event.player() == null) {
            return;
        }
        PlayerData data = plugin.data().get(event.player());
        if (data == null) {
            return;
        }
        PacketContainer packet = event.packet();
        if (event.type() == PacketType.PLAY_SERVER_SPAWN_ENTITY) {
            Integer id = packet.ints().readSafely(0);
            Double x = packet.doubles().readSafely(0);
            Double y = packet.doubles().readSafely(1);
            Double z = packet.doubles().readSafely(2);
            if (id == null || x == null || y == null || z == null) {
                return;
            }
            data.crystal().spawned(id, isEndCrystal(packet), x, y, z);
            return;
        }
        notifyDestroyed(data, packet);
    }

    private static void notifyDestroyed(PlayerData data, PacketContainer packet) {
        List<?> ids = packet.lists().readSafely(0);
        if (ids != null) {
            for (Object item : ids) {
                if (item instanceof Number n) {
                    data.crystal().destroyed(n.intValue());
                }
            }
            return;
        }
        int count = packet.fields().size();
        for (int i = 0; i < count; i++) {
            Object val = packet.fields().readSafely(i);
            if (val instanceof int[] arr) {
                for (int id : arr) {
                    data.crystal().destroyed(id);
                }
                return;
            }
        }
    }

    private static boolean isEndCrystal(PacketContainer packet) {
        int count = packet.fields().size();
        for (int i = 0; i < count; i++) {
            Object value = packet.fields().readSafely(i);
            if (value == null) {
                continue;
            }
            String cls = value.getClass().getName();
            if (cls.contains("EntityType") || cls.contains("EntityTypes")) {
                String text = String.valueOf(value).toLowerCase(Locale.ROOT);
                return text.contains("end_crystal");
            }
        }
        return false;
    }
}
