package me.everyone.oculusai.check.engine;

import me.everyone.oculusai.check.engine.world.EnvironmentSnapshot;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CheckStateTimingTest {
    @Test void environmentMustMatchPacketPositionAndRemainFresh() {
        var id = java.util.UUID.randomUUID();
        var world = (org.bukkit.World) java.lang.reflect.Proxy.newProxyInstance(
                org.bukkit.World.class.getClassLoader(), new Class<?>[]{org.bukkit.World.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("equals")) return proxy == args[0];
                    if (method.getName().equals("getUID")) return id;
                    throw new UnsupportedOperationException(method.getName());
                });
        CheckState state = ready();
        var at = new org.bukkit.Location(world, 0, 64, 0);
        assertFalse(state.environmentMatches(at, 1000));
        state.updateEnvironment(EnvironmentSnapshot.DEFAULT, at, 1000);
        assertTrue(state.environmentMatches(at, 1001));
        assertFalse(state.environmentMatches(at.clone().add(1, 0, 0), 1001));
        assertFalse(state.environmentMatches(at, 150_001_001));
        assertFalse(state.environmentMatches(at, 999));
        at.setY(100);
        assertTrue(state.environmentMatches(new org.bukkit.Location(world, 0, 64, 0), 1001));
    }
    private static PacketFrame move(long nanos, long tick) {
        return new PacketFrame(PacketFrame.Kind.POSITION, 0, 64, 0, 0, 0,
                true, true, false, 0, nanos, tick);
    }

    private static CheckState ready() {
        CheckState state = new CheckState();
        for (int i = 0; i < 61; i++) state.updateMovement(move(1_000_000_000L + i * 50_000_000L, i), null);
        state.recordTimerPacket(4_000_000_000L);
        return state;
    }

    @Test void glideExitRetainsGraceWhenPredictionsWereSkippedDuringFlight() {
        CheckState state = ready();
        // Accepted server events must preserve transitions without intervening predictions.
        assertTrue(state.updateGliding(true, 1_000_000_000L));
        assertTrue(state.updateGliding(false, 5_000_000_000L));
        for (int i = 0; i < 100; i++) {
            assertTrue(state.updateGliding(false, 5_100_000_000L));
        }
        assertFalse(state.updateGliding(false, 5_900_000_000L));
    }

    @Test void sustainedGlidingDoesNotExtendTransitionExemptionForever() {
        CheckState state = ready();
        for (int i = 0; i < 5; i++) state.updateGliding(true, 1_000_000_000L);
        assertFalse(state.updateGliding(true, 2_000_000_000L));
    }

    @Test void glideExitClearsActiveSetback() {
        CheckState state = ready();
        state.updateGliding(true, 1_000_000_000L);
        state.beginOrExtendLock(FlagContext.SetbackMode.HORIZONTAL, null, 0.0D);
        assertTrue(state.isSetbackLocked(System.currentTimeMillis()));
        assertTrue(state.updateGliding(false, 2_000_000_000L));
        assertFalse(state.isSetbackLocked(System.currentTimeMillis()));
    }

    @Test void packetBurstCannotExhaustElytraTransitionTime() {
        CheckState state = ready();
        state.updateElytraEquipment(false, 1_000_000_000L);
        for (int i = 0; i < 100; i++) {
            assertTrue(state.updateElytraEquipment(true, 1_100_000_000L));
        }
        assertFalse(state.updateElytraEquipment(true, 2_000_000_000L));
    }

    @Test void delayedPacketsRetainCreditForTheEntireFlush() {
        CheckState state = ready();
        state.recordTimerPacket(8_000_000_000L);
        for (int i = 0; i < 79; i++) state.recordTimerPacket(8_000_000_000L);
        assertEquals(-1000.0D, state.timerBalanceMs(), 0.001D);
    }

    @Test void sustainedAcceleratedClockStillExceedsLimit() {
        CheckState state = ready();
        for (int i = 1; i <= 160; i++) state.recordTimerPacket(4_000_000_000L + i * 40_000_000L);
        assertTrue(state.timerBalanceMs() > 450.0D);
    }

    @Test void recoveryEndsAfterRegularMovementResumes() {
        CheckState state = ready();
        state.updateMovement(move(4_500_000_000L, 90), null);
        assertTrue(state.isMovementRecovering());
        for (int i = 1; i <= 11; i++) state.updateMovement(move(4_500_000_000L + i * 50_000_000L, 90 + i), null);
        assertFalse(state.isMovementRecovering());
    }
    @Test void rotationOnlyPacketRequiresFreshPositionHistory() {
        CheckState state = ready();
        assertTrue(state.hasConsecutivePositions());
        state.updateMovement(new PacketFrame(PacketFrame.Kind.LOOK, 0, 0, 0, 10, 0,
                true, false, true, 0, 4_050_000_000L, 81), null);
        assertFalse(state.hasConsecutivePositions());
        state.updateMovement(move(4_100_000_000L, 82), null);
        assertFalse(state.hasConsecutivePositions());
        state.updateMovement(move(4_150_000_000L, 83), null);
        assertTrue(state.hasConsecutivePositions());
    }

    @Test void twoBunchedMovementPacketsStartRecovery() {
        CheckState state = ready();
        state.updateMovement(move(4_050_000_000L, 61), null);
        assertFalse(state.isMovementRecovering());
        state.updateMovement(move(4_055_000_000L, 61), null);
        assertTrue(state.isMovementRecovering());
    }

    @Test void simulationNeedsConsecutiveEvidenceOnTheSameAxis() {
        CheckState state = ready();
        assertEquals(0, state.confirmSimulationDeviation(1));
        assertEquals(0, state.confirmSimulationDeviation(2));
        assertEquals(2, state.confirmSimulationDeviation(2));
        state.markTeleport(null);
        assertEquals(0, state.confirmSimulationDeviation(2));
    }

    @Test void elytraEquipmentChangesExpireWithoutExtendingOnEveryPacket() {
        CheckState state = ready();
        assertFalse(state.updateElytraEquipment(false, 0L));
        for (int i = 0; i < 8; i++) assertTrue(state.updateElytraEquipment(true, 1_000_000_000L));
        assertFalse(state.updateElytraEquipment(true, 2_000_000_000L));
        assertTrue(state.updateElytraEquipment(false, 0L));
        state.markTeleport(null);
        assertFalse(state.updateElytraEquipment(false, 0L));
    }

    @Test void containerIgnoresMovementFromBeforeOpeningAndAfterClosing() {
        CheckState state = ready();
        state.inventoryOpened(4_000_000_000L);
        assertFalse(state.hasFreshContainerMovement(4_001_000_000L));
        for (int i = 1; i <= 11; i++) {
            state.updateMovement(move(4_000_000_000L + i * 50_000_000L, 60 + i), null);
        }
        assertTrue(state.hasFreshContainerMovement(4_560_000_000L));
        assertFalse(state.hasFreshContainerMovement(4_800_000_000L));
        state.inventoryOpened(0L);
        assertFalse(state.hasFreshContainerMovement(4_560_000_000L));
    }

    @Test void teleportDiscardsPositionHistoryAndRewarmsTimer() {
        CheckState state = ready();
        state.markTeleport(null);
        assertFalse(state.hasConsecutivePositions());
        assertEquals(-1000.0D, state.timerBalanceMs());
        state.updateMovement(move(4_050_000_000L, 81), null);
        assertFalse(state.hasConsecutivePositions());
    }
}
