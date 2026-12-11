package me.everyone.oculusai.check.engine;

import java.lang.reflect.Proxy;
import java.util.UUID;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsB;
import me.everyone.oculusai.check.impl.packetorder.PacketOrderC;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class PacketCompatibilityTest {
    private static PlayerData player() {
        UUID uuid = UUID.randomUUID();
        Player stub = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[]{Player.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> uuid;
                    case "getName" -> "Compatibility";
                    case "getEntityId" -> 1;
                    case "getLocation" -> new Location(null, 0, 64, 0);
                    default -> null;
                });
        return new PlayerData(stub);
    }

    @Test void repeatedValidSlotDoesNotAccumulateViolations() {
        PlayerData data = player();
        CheckState state = new CheckState();
        ViolationTracker tracker = new ViolationTracker();
        BadPacketsB check = new BadPacketsB(null);
        for (int i = 0; i < 20; i++) {
            assertNull(check.onPacket(null, data, state,
                    PacketFrame.simple(PacketFrame.Kind.HELD_ITEM_SLOT, 3, i), tracker));
        }
        assertEquals(0.0D, tracker.buffer(data.uuid(), check.id()));
    }

    @Test void invalidSlotStillCancels() {
        BadPacketsB check = new BadPacketsB(null);
        for (int slot : new int[]{-1, 9}) {
            assertNotNull(check.onPacket(null, player(), new CheckState(),
                    PacketFrame.simple(PacketFrame.Kind.HELD_ITEM_SLOT, slot, 1), new ViolationTracker()));
        }
    }

    @Test void targetsFromDifferentClientTicksMayArriveInOneServerTick() {
        PacketOrderC check = new PacketOrderC(null);
        PlayerData data = player();
        CheckState state = new CheckState();
        ViolationTracker tracker = new ViolationTracker();
        for (int target : new int[]{2, 3, 4}) {
            assertNull(check.onPacket(null, data, state,
                    PacketFrame.simple(PacketFrame.Kind.ATTACK, target, 1), tracker));
        }
    }
}
