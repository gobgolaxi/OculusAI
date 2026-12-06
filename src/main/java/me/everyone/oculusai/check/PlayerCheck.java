package me.everyone.oculusai.check;

import me.everyone.oculusai.util.player.PlayerData;

public interface PlayerCheck extends Check {

    CheckResult test(PlayerData data);
}
