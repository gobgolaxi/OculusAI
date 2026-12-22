package me.everyone.oculusai.check.ml;

import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

public interface CombatCheck extends Check {

    CheckResult test(Player attacker, PlayerData data, int targetEntityId);

    default boolean readsBlocks() {
        return false;
    }
}
