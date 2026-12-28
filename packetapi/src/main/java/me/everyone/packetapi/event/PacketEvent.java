package me.everyone.packetapi.event;

import io.netty.channel.Channel;
import java.util.Objects;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.PacketDirection;
import me.everyone.packetapi.protocol.PacketType;
import org.bukkit.entity.Player;

/**
 * Represents a single intercepted inbound or outbound Minecraft packet on a player's Netty channel.
 */
public final class PacketEvent {

    private final Player player;
    private final Channel channel;
    private final PacketDirection direction;
    private final long timestampNanos;
    private PacketContainer packet;
    private boolean cancelled;

    public PacketEvent(
            Player player,
            Channel channel,
            PacketDirection direction,
            PacketContainer packet,
            long timestampNanos
    ) {
        this.player = player;
        this.channel = channel;
        this.direction = Objects.requireNonNull(direction, "direction");
        this.packet = Objects.requireNonNull(packet, "packet");
        this.timestampNanos = timestampNanos;
    }

    public Player player() {
        return player;
    }

    public Channel channel() {
        return channel;
    }

    public void executeOnChannel(Runnable task) {
        if (channel != null && task != null) {
            channel.eventLoop().execute(task);
        }
    }

    public PacketDirection direction() {
        return direction;
    }

    public PacketType type() {
        return packet.type();
    }

    public PacketContainer packet() {
        return packet;
    }

    public void packet(PacketContainer replacement) {
        this.packet = Objects.requireNonNull(replacement, "replacement");
    }

    public long timestampNanos() {
        return timestampNanos;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
