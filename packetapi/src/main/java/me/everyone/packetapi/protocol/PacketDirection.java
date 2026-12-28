package me.everyone.packetapi.protocol;

/**
 * Direction of a Minecraft protocol packet relative to the server.
 */
public enum PacketDirection {
    /** Client -> Server (incoming). */
    SERVERBOUND,
    /** Server -> Client (outgoing). */
    CLIENTBOUND
}
