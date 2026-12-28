package me.everyone.packetapi.wrapper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketType;
import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;

/**
 * Builds {@code ENTITY_EQUIPMENT} packets ({@code ClientboundSetEquipmentPacket} /
 * {@code PacketPlayOutEntityEquipment}) without ProtocolLib.
 */
public final class EntityEquipmentPackets {

    private EntityEquipmentPackets() {
    }

    public static PacketContainer create(
            NmsClassResolver resolver,
            int entityId,
            Map<EquipmentSlot, ItemStack> equipment
    ) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_ENTITY_EQUIPMENT);
        if (packetClass == null) {
            throw new IllegalStateException("ENTITY_EQUIPMENT packet class not resolved");
        }
        try {
            Class<?> pairClass = Class.forName("com.mojang.datafixers.util.Pair");
            Method pairOf = pairClass.getMethod("of", Object.class, Object.class);
            Class<?> nmsSlotClass = resolveNmsSlotClass();
            Method asNmsCopy = resolveAsNmsCopy();

            List<Object> pairs = new ArrayList<>(equipment.size());
            for (var entry : equipment.entrySet()) {
                Object nmsSlot = resolveEnumConstant(nmsSlotClass, entry.getKey().name());
                Object nmsItem = asNmsCopy.invoke(null, entry.getValue());
                pairs.add(pairOf.invoke(null, nmsSlot, nmsItem));
            }
            Constructor<?> ctor = packetClass.getConstructor(int.class, List.class);
            return new PacketContainer(PacketType.PLAY_SERVER_ENTITY_EQUIPMENT,
                    ctor.newInstance(entityId, pairs));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not build ENTITY_EQUIPMENT packet", failure);
        }
    }

    private static Class<?> resolveNmsSlotClass() throws ClassNotFoundException {
        for (String name : new String[]{
                "net.minecraft.world.entity.EquipmentSlot",
                "net.minecraft.server.v1_16_R3.EnumItemSlot"}) {
            try {
                return Class.forName(name);
            } catch (ClassNotFoundException ignored) {
            }
        }
        throw new ClassNotFoundException("Could not locate NMS EquipmentSlot enum");
    }

    private static Method resolveAsNmsCopy() throws ReflectiveOperationException {
        String obcPkg = Bukkit.getServer() != null
                ? Bukkit.getServer().getClass().getPackage().getName()
                : "org.bukkit.craftbukkit";
        Class<?> craftItemStack = Class.forName(obcPkg + ".inventory.CraftItemStack");
        return craftItemStack.getMethod("asNMSCopy", ItemStack.class);
    }

    private static Object resolveEnumConstant(Class<?> enumClass, String name) {
        for (Object constant : enumClass.getEnumConstants()) {
            if (constant.toString().equalsIgnoreCase(name)) {
                return constant;
            }
        }
        throw new IllegalArgumentException("Unknown equipment slot constant: " + name);
    }
}
