package me.everyone.packetapi.wrapper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketAllocator;
import me.everyone.packetapi.protocol.PacketType;

/**
 * Builds {@code PLAYER_INFO} (add/update) and {@code PLAYER_INFO_REMOVE} packets
 * for NPC/tab-list entries across 1.19.3–26.2+ and 1.16.5 without ProtocolLib.
 */
public final class PlayerInfoPackets {

    public record ProfileEntry(
            UUID uuid,
            String name,
            String skinTexture,
            String skinSignature,
            GameModeType gameMode,
            int latencyMs,
            boolean listed,
            String displayName,
            int listOrder
    ) {
        public ProfileEntry(UUID uuid, String name) {
            this(uuid, name, null, null, GameModeType.SURVIVAL, 0, false, null, 0);
        }

        public ProfileEntry(UUID uuid, String name, String skinTexture, String skinSignature,
                            GameModeType gameMode, int latencyMs, boolean listed) {
            this(uuid, name, skinTexture, skinSignature, gameMode, latencyMs, listed, null, 0);
        }
    }

    private PlayerInfoPackets() {
    }

    public static PacketContainer removePlayers(NmsClassResolver resolver, List<UUID> uuids) {
        Class<?> removeClass = resolver.nmsClass(PacketType.PLAY_SERVER_PLAYER_INFO_REMOVE);
        if (removeClass != null) {
            try {
                Constructor<?> ctor = removeClass.getDeclaredConstructor(List.class);
                ctor.setAccessible(true);
                return new PacketContainer(PacketType.PLAY_SERVER_PLAYER_INFO_REMOVE, ctor.newInstance(uuids));
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Could not build PLAYER_INFO_REMOVE packet", failure);
            }
        }
        // 1.16.5 fallback: PacketPlayOutPlayerInfo(REMOVE_PLAYER)
        return buildLegacyPlayerInfo(resolver, "REMOVE_PLAYER",
                new ProfileEntry(uuids.get(0), ""));
    }

    public static PacketContainer addPlayer(NmsClassResolver resolver, ProfileEntry entry) {
        return buildModernOrLegacy(resolver, entry, true);
    }

    public static PacketContainer updateDisplayName(NmsClassResolver resolver, ProfileEntry entry) {
        return buildModernOrLegacy(resolver, entry, false);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static PacketContainer buildModernOrLegacy(NmsClassResolver resolver, ProfileEntry entry, boolean add) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_PLAYER_INFO);
        if (packetClass == null) {
            throw new IllegalStateException("PLAYER_INFO packet class not resolved");
        }
        try {
            Class<? extends Enum> actionEnum = (Class<? extends Enum>)
                    Class.forName("net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket$Action");
            Class<?> entryClass = Class.forName(
                    "net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket$Entry");
            Object profile = buildGameProfile(entry);
            Object gameType = resolveGameType(entry.gameMode());
            Object displayComponent = entry.displayName() != null ? toModernComponent(entry.displayName()) : null;

            Object nmsEntry = constructModernEntry(entryClass, entry, profile, gameType, displayComponent);

            EnumSet actions = EnumSet.noneOf(actionEnum);
            if (add) {
                actions.add(Enum.valueOf(actionEnum, "ADD_PLAYER"));
                actions.add(Enum.valueOf(actionEnum, "UPDATE_LISTED"));
                actions.add(Enum.valueOf(actionEnum, "UPDATE_GAME_MODE"));
                actions.add(Enum.valueOf(actionEnum, "UPDATE_LATENCY"));
                if (displayComponent != null) {
                    actions.add(Enum.valueOf(actionEnum, "UPDATE_DISPLAY_NAME"));
                }
                try {
                    actions.add(Enum.valueOf(actionEnum, "UPDATE_LIST_ORDER"));
                } catch (IllegalArgumentException ignored) {
                }
            } else {
                actions.add(Enum.valueOf(actionEnum, "UPDATE_DISPLAY_NAME"));
            }

            Constructor<?> pktCtor = packetClass.getConstructor(EnumSet.class, List.class);
            return new PacketContainer(PacketType.PLAY_SERVER_PLAYER_INFO,
                    pktCtor.newInstance(actions, List.of(nmsEntry)));
        } catch (ClassNotFoundException legacy) {
            return buildLegacyPlayerInfo(resolver, add ? "ADD_PLAYER" : "UPDATE_DISPLAY_NAME", entry);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not build PLAYER_INFO packet", failure);
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static PacketContainer buildLegacyPlayerInfo(
            NmsClassResolver resolver,
            String actionName,
            ProfileEntry entry
    ) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_PLAYER_INFO);
        if (packetClass == null) {
            throw new IllegalStateException("PLAYER_INFO packet class not resolved");
        }
        try {
            String pkg = packetClass.getPackage().getName();
            Class<? extends Enum> actionEnum = (Class<? extends Enum>)
                    Class.forName(pkg + ".PacketPlayOutPlayerInfo$EnumPlayerInfoAction");
            Class<?> dataClass = Class.forName(pkg + ".PacketPlayOutPlayerInfo$PlayerInfoData");
            Object profile = buildGameProfile(entry);
            Object gameMode = resolveLegacyGameMode(pkg, entry.gameMode());
            Object display = entry.displayName() != null
                    ? Class.forName(pkg + ".ChatComponentText").getConstructor(String.class).newInstance(entry.displayName())
                    : null;

            Object packet = PacketAllocator.allocate(packetClass);
            Object data = null;
            for (Constructor<?> ctor : dataClass.getDeclaredConstructors()) {
                if (ctor.getParameterCount() == 5) {
                    ctor.setAccessible(true);
                    data = ctor.newInstance(packet, profile, entry.latencyMs(), gameMode, display);
                    break;
                }
            }
            PacketContainer container = new PacketContainer(PacketType.PLAY_SERVER_PLAYER_INFO, packet);
            Object action = Enum.valueOf(actionEnum, actionName);
            for (int i = 0; i < container.fields().size(); i++) {
                var field = container.fields();
                Object cur = field.readSafely(i);
                if (cur == null) {
                    field.writeSafely(i, action);
                }
            }
            if (data != null) {
                container.lists().writeSafely(0, List.of(data));
            }
            return container;
        } catch (Throwable failure) {
            throw new IllegalStateException("Could not build legacy PLAYER_INFO packet", failure);
        }
    }

    private static Object constructModernEntry(
            Class<?> entryClass,
            ProfileEntry entry,
            Object profile,
            Object gameType,
            Object displayComponent
    ) throws ReflectiveOperationException {
        for (Constructor<?> ctor : entryClass.getConstructors()) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 7 && params[0] == UUID.class) {
                return ctor.newInstance(entry.uuid(), profile, entry.listed(), entry.latencyMs(),
                        gameType, displayComponent, null);
            }
            if (params.length == 8 && params[0] == UUID.class
                    && params[6] == boolean.class && params[7] == int.class) {
                return ctor.newInstance(entry.uuid(), profile, entry.listed(), entry.latencyMs(),
                        gameType, displayComponent, true, entry.listOrder());
            }
            if (params.length == 9 && params[0] == UUID.class) {
                return ctor.newInstance(entry.uuid(), profile, entry.listed(), entry.latencyMs(),
                        gameType, displayComponent, true, entry.listOrder(), null);
            }
        }
        throw new NoSuchMethodException("No matching PlayerInfoUpdatePacket$Entry constructor found");
    }

    private static Object toModernComponent(String text) throws ReflectiveOperationException {
        Class<?> componentClass = Class.forName("net.minecraft.network.chat.Component");
        return componentClass.getMethod("literal", String.class).invoke(null, text);
    }

    private static Object buildGameProfile(ProfileEntry entry) throws ReflectiveOperationException {
        Class<?> profileClass = Class.forName("com.mojang.authlib.GameProfile");
        Object profile = profileClass.getConstructor(UUID.class, String.class)
                .newInstance(entry.uuid(), entry.name());
        if (entry.skinTexture() != null && !entry.skinTexture().isBlank()) {
            Class<?> propertyClass = Class.forName("com.mojang.authlib.properties.Property");
            Object property = entry.skinSignature() != null && !entry.skinSignature().isBlank()
                    ? propertyClass.getConstructor(String.class, String.class, String.class)
                            .newInstance("textures", entry.skinTexture(), entry.skinSignature())
                    : propertyClass.getConstructor(String.class, String.class)
                            .newInstance("textures", entry.skinTexture());
            Method getProperties;
            try {
                getProperties = profileClass.getMethod("getProperties");
            } catch (NoSuchMethodException modernAuthlib) {
                // Modern authlib uses a record and an immutable property map.
                ClassLoader loader = profileClass.getClassLoader();
                Class<?> multimap = Class.forName("com.google.common.collect.Multimap", true, loader);
                Class<?> immutableMultimap = Class.forName("com.google.common.collect.ImmutableMultimap", true, loader);
                Object textures = immutableMultimap.getMethod("of", Object.class, Object.class)
                        .invoke(null, "textures", property);
                Class<?> propertyMap = profileClass.getMethod("properties").getReturnType();
                Object properties = propertyMap.getConstructor(multimap).newInstance(textures);
                return profileClass.getConstructor(UUID.class, String.class, propertyMap)
                        .newInstance(entry.uuid(), entry.name(), properties);
            }
            Object map = getProperties.invoke(profile);
            Method put = map.getClass().getMethod("put", Object.class, Object.class);
            put.invoke(map, "textures", property);
        }
        return profile;
    }

    private static Object resolveGameType(GameModeType mode) throws ReflectiveOperationException {
        Class<?> gameTypeClass = Class.forName("net.minecraft.world.level.GameType");
        for (Object constant : gameTypeClass.getEnumConstants()) {
            if (constant.toString().equalsIgnoreCase(mode.name())) {
                return constant;
            }
        }
        return gameTypeClass.getEnumConstants()[0];
    }

    private static Object resolveLegacyGameMode(String pkg, GameModeType mode) throws ReflectiveOperationException {
        Class<?> enumClass = Class.forName(pkg + ".EnumGamemode");
        for (Object constant : enumClass.getEnumConstants()) {
            if (constant.toString().equalsIgnoreCase(mode.name())) {
                return constant;
            }
        }
        return enumClass.getEnumConstants()[0];
    }
}
