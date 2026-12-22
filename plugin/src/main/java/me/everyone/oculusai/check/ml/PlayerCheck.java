package me.everyone.oculusai.check.ml;

import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.player.PlayerData;

public interface PlayerCheck extends Check {

    CheckResult test(PlayerData data);
}
