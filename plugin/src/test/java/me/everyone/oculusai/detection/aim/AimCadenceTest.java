package me.everyone.oculusai.detection.aim;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class AimCadenceTest {
    @Test
    void windowsAdvanceByHalfTheirLengthLikeInTraining() {
        assertEquals(32L, AimDetection.windowSteps(64) * 2L);
        assertEquals(10L, AimDetection.windowSteps(20) * 2L);
        assertEquals(1L, AimDetection.windowSteps(3));
    }
}
