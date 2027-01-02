package me.everyone.oculusai.check;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MovementSwitchTest {

    private record Named(String id) implements Check {
        @Override
        public boolean enabledByDefault() {
            return false;
        }
    }

    private static final List<Check> CHECKS = List.of(new Named("simulation"), new Named("reach"), new Named("airstuck"));

    private static YamlConfiguration old(String yaml) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        config.setDefaults(shipped());
        return config;
    }

    private static YamlConfiguration shipped() {
        return YamlConfiguration.loadConfiguration(new InputStreamReader(
                MovementSwitchTest.class.getResourceAsStream("/config.yml"), StandardCharsets.UTF_8));
    }

    private static long on(YamlConfiguration config) {
        return CHECKS.stream().filter(check -> check.enabled(config)).count();
    }

    @Test
    void aNewConfigRunsOnlyTheNeuralChecks() {
        YamlConfiguration config = shipped();
        assertFalse(Checks.separate(config, CHECKS));
        assertFalse(Checks.moving(config, CHECKS));
        assertTrue(config.getBoolean("checks.aim.enabled"));
        assertTrue(config.getBoolean("checks.crystal.enabled"));
        for (String id : config.getConfigurationSection("checks").getKeys(false)) {
            boolean neural = id.equals("aim") || id.equals("crystal");
            if (config.isConfigurationSection("checks." + id)) {
                assertEquals(neural, config.getBoolean("checks." + id + ".enabled"), id);
            }
        }
    }

    @Test
    void anOldConfigWithTheSwitchOffKeepsThemOff() throws Exception {
        for (String yaml : List.of("checks:\n  simulation:\n    enabled: true\n",
                "checks:\n  movement-flags: false\n  reach:\n    enabled: true\n")) {
            YamlConfiguration config = old(yaml);
            assertTrue(Checks.separate(config, CHECKS));
            assertEquals(0, on(config));
            assertFalse(Checks.separate(config, CHECKS));
        }
    }

    @Test
    void anOldConfigWithTheSwitchOnKeepsWhatRan() throws Exception {
        YamlConfiguration config = old("checks:\n  movement-flags: true\n  reach:\n    enabled: false\n");
        assertTrue(Checks.separate(config, CHECKS));
        assertEquals(2, on(config));
        assertFalse(config.getBoolean("checks.reach.enabled"));
        assertTrue(Checks.moving(config, CHECKS));
    }

    @Test
    void theButtonTurnsAllOffAndOn() throws Exception {
        YamlConfiguration config = shipped();
        Checks.move(config, CHECKS, true);
        assertEquals(3, on(config));
        assertTrue(Checks.moving(config, CHECKS));
        Checks.move(config, CHECKS, false);
        assertEquals(0, on(config));
        assertFalse(Checks.moving(config, CHECKS));
    }
}
