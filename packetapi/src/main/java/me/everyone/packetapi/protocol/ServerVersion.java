package me.everyone.packetapi.protocol;

import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;

/**
 * Parses and compares the running Minecraft server version (e.g. 1.16.5, 1.21.11, 26.2)
 * without relying on hardcoded CraftBukkit package suffixes.
 */
public record ServerVersion(int major, int minor, int patch) implements Comparable<ServerVersion> {

    private static final Pattern VERSION_PATTERN = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?");
    public static final ServerVersion UNKNOWN = new ServerVersion(0, 0, 0);

    public static ServerVersion detect() {
        try {
            if (Bukkit.getServer() == null) {
                return UNKNOWN;
            }
            String raw = Bukkit.getBukkitVersion();
            return parse(raw);
        } catch (Throwable ignored) {
            return UNKNOWN;
        }
    }

    public static ServerVersion parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNKNOWN;
        }
        Matcher matcher = VERSION_PATTERN.matcher(raw);
        if (!matcher.find()) {
            return UNKNOWN;
        }
        int maj = Integer.parseInt(matcher.group(1));
        int min = Integer.parseInt(matcher.group(2));
        int pat = matcher.group(3) != null ? Integer.parseInt(matcher.group(3)) : 0;
        return new ServerVersion(maj, min, pat);
    }

    public boolean isAtLeast(int maj, int min, int pat) {
        return compareTo(new ServerVersion(maj, min, pat)) >= 0;
    }

    /** True on 1.19.3+ (DataValue metadata list & split PlayerInfoUpdate/Remove packets). */
    public boolean usesModernMetadataAndPlayerInfo() {
        return isAtLeast(1, 19, 3);
    }

    /** True on 1.21.2+ (ClientboundEntityPositionSyncPacket / PositionMoveRotation). */
    public boolean usesPositionSyncPacket() {
        return isAtLeast(1, 21, 2);
    }

    /** True on 26.2+ (dedicated ServerboundAttackPacket). */
    public boolean usesNextGenProtocol() {
        return major >= 26;
    }

    @Override
    public int compareTo(ServerVersion other) {
        int c = Integer.compare(this.major, other.major);
        if (c != 0) return c;
        c = Integer.compare(this.minor, other.minor);
        if (c != 0) return c;
        return Integer.compare(this.patch, other.patch);
    }

    @Override
    public String toString() {
        return patch > 0 ? major + "." + minor + "." + patch : major + "." + minor;
    }
}
