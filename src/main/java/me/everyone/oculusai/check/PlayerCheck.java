package me.everyone.oculusai.check;

import me.everyone.oculusai.player.PlayerData;

public interface PlayerCheck extends Check {

    CheckResult test(PlayerData data);
}
