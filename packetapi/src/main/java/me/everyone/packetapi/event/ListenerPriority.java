package me.everyone.packetapi.event;

/**
 * Execution order for registered {@link PacketListener}s. Lower ordinal runs first;
 * {@link #MONITOR} runs last and should observe without mutating cancellation state.
 */
public enum ListenerPriority {
    LOWEST,
    LOW,
    NORMAL,
    HIGH,
    HIGHEST,
    MONITOR
}
