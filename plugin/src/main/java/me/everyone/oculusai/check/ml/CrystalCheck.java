package me.everyone.oculusai.check.ml;

import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.player.PlayerData;

public final class CrystalCheck implements PlayerCheck {

    private final OculusAI plugin;

    public CrystalCheck(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "crystal";
    }

    @Override
    public CheckResult test(PlayerData data) {
        if (!plugin.getConfig().getBoolean(enabledPath(), true)
                || data.crystal().buffer() < plugin.config().alertAt()) {
            return CheckResult.pass();
        }
        return CheckResult.fail(plugin.lang().textOr("check.reason.crystal", "crystal model above the line"));
    }
}
