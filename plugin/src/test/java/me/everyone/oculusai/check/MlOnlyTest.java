package me.everyone.oculusai.check;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MlOnlyTest {
    @Test
    void onlyModelChecksAreRegisteredEvenAfterReload() {
        Checks checks = new Checks(null);
        checks.enable();
        for (int i = 0; i < 2; i++) {
            assertEquals(List.of("aim", "crystal"), checks.all().stream().map(Check::id).toList());
            checks.reload();
        }
        checks.disable();
        assertTrue(checks.all().isEmpty());
    }
}
