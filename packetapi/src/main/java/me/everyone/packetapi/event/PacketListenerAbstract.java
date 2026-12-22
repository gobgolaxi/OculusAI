package me.everyone.packetapi.event;

import java.util.EnumSet;
import java.util.Set;
import me.everyone.packetapi.protocol.PacketType;

/**
 * Ergonomic base class for packet listeners (analogous to PacketEvents' {@code PacketListenerAbstract}
 * and ProtocolLib's {@code PacketAdapter}).
 */
public abstract class PacketListenerAbstract implements PacketListener {

    private final ListenerPriority priority;
    private final Set<PacketType> types;

    protected PacketListenerAbstract(ListenerPriority priority, PacketType... types) {
        this.priority = priority != null ? priority : ListenerPriority.NORMAL;
        if (types == null || types.length == 0) {
            this.types = Set.of();
        } else {
            EnumSet<PacketType> set = EnumSet.noneOf(PacketType.class);
            for (PacketType type : types) {
                if (type != null && type != PacketType.UNKNOWN) {
                    set.add(type);
                }
            }
            this.types = Set.copyOf(set);
        }
    }

    protected PacketListenerAbstract(PacketType... types) {
        this(ListenerPriority.NORMAL, types);
    }

    @Override
    public final ListenerPriority priority() {
        return priority;
    }

    @Override
    public final Set<PacketType> types() {
        return types;
    }
}
