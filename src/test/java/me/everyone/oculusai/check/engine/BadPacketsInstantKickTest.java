package me.everyone.oculusai.check.engine;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsA;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsB;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsC;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsG;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsH;
import me.everyone.oculusai.check.impl.player.AutoTotemA;
import me.everyone.oculusai.check.impl.player.InventoryMoveA;
import me.everyone.oculusai.check.impl.player.InventorySwapA;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class BadPacketsInstantKickTest {

    private static Player stubPlayer(GameMode mode, boolean gliding) {
        UUID uuid = UUID.randomUUID();
        return (Player) Proxy.newProxyInstance(Player.class.getClassLoader(),
                new Class<?>[]{Player.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getUniqueId" -> uuid;
                    case "getName" -> "Tester";
                    case "getEntityId" -> 42;
                    case "getLocation" -> new Location(null, 0, 64, 0);
                    case "getGameMode" -> mode;
                    case "isDead", "isFlying", "getAllowFlight", "isInsideVehicle", "isRiptiding" -> false;
                    case "isGliding" -> gliding;
                    case "getActivePotionEffects" -> List.of();
                    default -> null;
                });
    }

    private static PacketFrame pos(double x, double y, double z, long tick) {
        return new PacketFrame(PacketFrame.Kind.POSITION, x, y, z, 0.0F, 0.0F,
                false, true, false, 0, 1_000_000_000L + tick * 50_000_000L, tick);
    }

    private static CheckState readyState() {
        CheckState state = new CheckState();
        for (int i = 0; i < 65; i++) {
            state.updateMovement(pos(0.0D, 64.0D, 0.0D, i), null);
        }
        return state;
    }

    @Test
    void swapAndInventoryChecksAreDisabledByDefault() {
        assertFalse(new InventorySwapA(null).defaultEnabled());
        assertFalse(new AutoTotemA(null).defaultEnabled());
        assertFalse(new InventoryMoveA(null).defaultEnabled());
    }

    @Test
    void badPacketsABCTriggerInstantKick() {
        Player p = stubPlayer(GameMode.SURVIVAL, false);
        PlayerData data = new PlayerData(p);
        CheckState state = readyState();
        ViolationTracker tracker = new ViolationTracker();

        FlagContext pitchFlag = new BadPacketsA(null).onPacket(p, data, state,
                PacketFrame.movement(PacketFrame.Kind.LOOK, 0, 0, 0, 0.0F, 95.0F, true, false, true, 100), tracker);
        assertNotNull(pitchFlag);
        assertTrue(pitchFlag.instantKick());
        assertTrue(pitchFlag.cancel());

        // Exact 90.0f pitch must never flag
        assertNull(new BadPacketsA(null).onPacket(p, data, state,
                PacketFrame.movement(PacketFrame.Kind.LOOK, 0, 0, 0, 0.0F, 90.0F, true, false, true, 101), tracker));

        FlagContext slotFlag = new BadPacketsB(null).onPacket(p, data, state,
                PacketFrame.simple(PacketFrame.Kind.HELD_ITEM_SLOT, 9, 102), tracker);
        assertNotNull(slotFlag);
        assertTrue(slotFlag.instantKick());

        FlagContext selfHitFlag = new BadPacketsC(null).onPacket(p, data, state,
                PacketFrame.simple(PacketFrame.Kind.ATTACK, 42, 103), tracker);
        assertNotNull(selfHitFlag);
        assertTrue(selfHitFlag.instantKick());
    }

    @Test
    void badPacketsGCatchesMaceUpDownClipAndHugeVerticalJump() {
        Player p = stubPlayer(GameMode.SURVIVAL, false);
        PlayerData data = new PlayerData(p);
        BadPacketsG check = new BadPacketsG(null);

        // A large upward step alone is insufficient; the abrupt return confirms the clip.
        CheckState state1 = readyState();
        ViolationTracker tracker1 = new ViolationTracker();
        PacketFrame jumpUp = pos(0.0D, 89.0D, 0.0D, 70);
        state1.updateMovement(jumpUp, null);
        FlagContext f1 = check.onPacket(p, data, state1, jumpUp, tracker1);
        assertNull(f1);
        PacketFrame returnDown = pos(0.0D, 64.0D, 0.0D, 71);
        state1.updateMovement(returnDown, null);
        f1 = check.onPacket(p, data, state1, returnDown, tracker1);
        assertNotNull(f1);
        assertTrue(f1.instantKick());

        // 2. Multi-packet Mace clip: +4, +4, -8 in 3 packets -> instant kick
        CheckState state2 = readyState();
        ViolationTracker tracker2 = new ViolationTracker();
        double[] ys = {68.0D, 72.0D, 64.0D};
        FlagContext clipFlag = null;
        for (int i = 0; i < ys.length; i++) {
            PacketFrame frame = pos(0.0D, ys[i], 0.0D, 70 + i);
            state2.updateMovement(frame, null);
            clipFlag = check.onPacket(p, data, state2, frame, tracker2);
        }
        assertNotNull(clipFlag);
        assertTrue(clipFlag.instantKick());

        // 3. Split-packet Mace clip: +1.2 x 6 packets up, then -7.2 down -> instant kick
        CheckState state3 = readyState();
        ViolationTracker tracker3 = new ViolationTracker();
        double y = 64.0D;
        FlagContext burstFlag = null;
        for (int i = 0; i < 6; i++) {
            y += 1.2D;
            PacketFrame frame = pos(0.0D, y, 0.0D, 70 + i);
            state3.updateMovement(frame, null);
            assertNull(check.onPacket(p, data, state3, frame, tracker3));
        }
        PacketFrame drop = pos(0.0D, 64.0D, 0.0D, 76);
        state3.updateMovement(drop, null);
        burstFlag = check.onPacket(p, data, state3, drop, tracker3);
        assertNotNull(burstFlag);
        assertTrue(burstFlag.instantKick());
    }

    @Test
    void badPacketsGAllowsLegitArcsTeleportsAndElytra() {
        Player survival = stubPlayer(GameMode.SURVIVAL, false);
        PlayerData data = new PlayerData(survival);
        BadPacketsG check = new BadPacketsG(null);
        ViolationTracker tracker = new ViolationTracker();

        // 1. Legit Wind Charge ballistic arc (even without velocity event!) under vanilla gravity
        CheckState state1 = readyState();
        double y = 64.0D;
        double vy = 1.50D;
        for (int i = 0; i < 35; i++) {
            y += vy;
            vy = (vy - 0.08D) * 0.98D;
            PacketFrame frame = pos(0.0D, y, 0.0D, 70 + i);
            state1.updateMovement(frame, null);
            assertNull(check.onPacket(survival, data, state1, frame, tracker),
                    "Legit ballistic arc must never flag at tick " + i);
        }

        // 2. Server teleport (+80 blocks) with Server.POSITION grace -> never flags
        CheckState state2 = readyState();
        state2.markServerTeleport();
        PacketFrame tpDest = pos(0.0D, 144.0D, 0.0D, 70);
        state2.updateMovement(tpDest, null);
        assertNull(check.onPacket(survival, data, state2, tpDest, tracker));

        // 3. Elytra gliding -> never flags
        Player gliding = stubPlayer(GameMode.SURVIVAL, true);
        CheckState state3 = readyState();
        PacketFrame dive = pos(0.0D, 40.0D, 0.0D, 70);
        state3.updateMovement(dive, null);
        assertNull(check.onPacket(gliding, new PlayerData(gliding), state3, dive, tracker));

        // 4. Legit fall at terminal velocity (-3.92 b/t for 30 ticks) -> never flags
        CheckState state4 = readyState();
        double fy = 64.0D;
        for (int i = 0; i < 30; i++) {
            fy -= 3.92D;
            PacketFrame frame = pos(0.0D, fy, 0.0D, 70 + i);
            state4.updateMovement(frame, null);
            assertNull(check.onPacket(survival, data, state4, frame, tracker));
        }
    }

    @Test
    void badPacketsHCatchesCorruptedHugePacketsAndAllowsLagFlush() {
        Player p = stubPlayer(GameMode.SURVIVAL, false);
        PlayerData data = new PlayerData(p);
        BadPacketsH check = new BadPacketsH(null);
        ViolationTracker tracker = new ViolationTracker();

        // NaN position -> instant kick
        FlagContext nanFlag = check.checkPreMovement(p, data, readyState(),
                pos(Double.NaN, 64.0D, 0.0D, 70), tracker);
        assertNotNull(nanFlag);
        assertTrue(nanFlag.instantKick());

        // Out-of-world position -> instant kick
        FlagContext oobFlag = check.checkPreMovement(p, data, readyState(),
                pos(4.0E7D, 64.0D, 0.0D, 70), tracker);
        assertNotNull(oobFlag);
        assertTrue(oobFlag.instantKick());

        // Massive 200-block single-packet delta without teleport -> instant kick
        FlagContext deltaFlag = check.checkPreMovement(p, data, readyState(),
                pos(200.0D, 64.0D, 0.0D, 70), tracker);
        assertNotNull(deltaFlag);
        assertTrue(deltaFlag.instantKick());

        // Same 200-block jump WITH server teleport grace -> NO flag
        CheckState tpState = readyState();
        tpState.markServerTeleport();
        assertNull(check.checkPreMovement(p, data, tpState, pos(200.0D, 64.0D, 0.0D, 70), tracker));

        // Legit 40-packet lag flush in 1 tick -> NO flag
        CheckState lagState = readyState();
        for (int i = 0; i < 40; i++) {
            PacketFrame f = pos(i * 0.2D, 64.0D, 0.0D, 70);
            assertNull(check.checkPreMovement(p, data, lagState, f, tracker));
            lagState.updateMovement(f, null);
        }

        // A long server/network stall may deliver hundreds of valid packets together.
        CheckState floodState = readyState();
        for (int i = 0; i < 1000; i++) {
            PacketFrame f = pos(0.0D, 64.0D, 0.0D, 70);
            assertNull(check.checkPreMovement(p, data, floodState, f, tracker));
            floodState.updateMovement(f, null);
        }
    }

    @Test
    void teleportGraceExpiresEvenWithoutConfirmation() {
        CheckState state = readyState();
        state.markServerTeleport();
        state.markServerTeleport();
        assertTrue(state.isServerTeleportGrace(System.currentTimeMillis()));
        state.consumeServerTeleport();
        assertFalse(state.isServerTeleportGrace(System.currentTimeMillis() + 3000));
    }

    @Test
    void validHotbarSwapsNeverKick() {
        Player p = stubPlayer(GameMode.SURVIVAL, false);
        PlayerData data = new PlayerData(p);
        CheckState state = readyState();
        BadPacketsB check = new BadPacketsB(null);
        ViolationTracker tracker = new ViolationTracker();
        for (int i = 0; i < 200; i++) {
            assertNull(check.onPacket(p, data, state,
                    PacketFrame.simple(PacketFrame.Kind.HELD_ITEM_SLOT, i % 9, 100), tracker));
        }
        assertFalse(new InventorySwapA(null).enabled());
        assertFalse(new AutoTotemA(null).enabled());
        assertFalse(new InventoryMoveA(null).enabled());
    }

    @Test
    void hugeElytraDeltaIsNotAnInstantKick() {
        Player p = stubPlayer(GameMode.SURVIVAL, true);
        assertNull(new BadPacketsH(null).checkPreMovement(p, new PlayerData(p), readyState(),
                pos(200, 64, 0, 70), new ViolationTracker()));
    }
    @Test
    void largeBallisticLaunchDoesNotLookLikeAClip() {
        Player p = stubPlayer(GameMode.SURVIVAL, false);
        PlayerData data = new PlayerData(p);
        CheckState state = readyState();
        BadPacketsG check = new BadPacketsG(null);
        double y = 64;
        double vy = 25;
        for (int i = 0; i < 250; i++) {
            y += vy;
            vy = (vy - 0.08) * 0.98;
            PacketFrame frame = pos(0, y, 0, 70 + i);
            state.updateMovement(frame, null);
            assertNull(check.onPacket(p, data, state, frame, new ViolationTracker()));
        }
    }

    @Test
    void velocityAndPluginMotionResetAnIncompleteClip() {
        Player p = stubPlayer(GameMode.SURVIVAL, false);
        PlayerData data = new PlayerData(p);
        BadPacketsG check = new BadPacketsG(null);
        for (boolean pluginMotion : new boolean[]{false, true}) {
            CheckState state = readyState();
            PacketFrame up = pos(0, 72, 0, 70);
            state.updateMovement(up, null);
            assertNull(check.onPacket(p, data, state, up, new ViolationTracker()));
            if (pluginMotion) state.markPluginMotion(20);
            else state.markVelocity(0, -8, 0);
            PacketFrame down = pos(0, 64, 0, 71);
            state.updateMovement(down, null);
            assertNull(check.onPacket(p, data, state, down, new ViolationTracker()));
        }
    }

}
