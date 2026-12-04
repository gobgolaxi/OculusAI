package me.everyone.oculusai.check;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

final class MitigationTest {

    @Test
    void returnsFullDamageBelowThreshold() {
        assertEquals(1.0D, Mitigation.multiplier(0.0D, 8.0D, 14.0D, 0.35D), 1e-9);
        assertEquals(1.0D, Mitigation.multiplier(8.0D, 8.0D, 14.0D, 0.35D), 1e-9);
        assertEquals(1.0D, Mitigation.multiplier(Double.NaN, 8.0D, 14.0D, 0.35D), 1e-9);
    }

    @Test
    void interpolatesLinearlyBetweenStartAndFull() {
        assertEquals(0.675D, Mitigation.multiplier(11.0D, 8.0D, 14.0D, 0.35D), 1e-9);
    }

    @Test
    void clampsAtMinMultiplierAboveFull() {
        assertEquals(0.35D, Mitigation.multiplier(14.0D, 8.0D, 14.0D, 0.35D), 1e-9);
        assertEquals(0.35D, Mitigation.multiplier(25.0D, 8.0D, 14.0D, 0.35D), 1e-9);
        assertEquals(0.0D, Mitigation.multiplier(15.0D, 8.0D, 14.0D, -0.5D), 1e-9);
    }
}
