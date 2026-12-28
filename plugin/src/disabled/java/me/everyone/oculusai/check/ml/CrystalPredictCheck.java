package me.everyone.oculusai.check.ml;

import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.OculusAI;

public final class CrystalPredictCheck implements Check {

    private final OculusAI plugin;

    public CrystalPredictCheck(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "crystalpredict";
    }

    @Override
    public int confirmations() {
        return Math.max(1, plugin.getConfig().getInt("checks." + id() + ".confirmations", 2));
    }

    @Override
    public boolean testOnly() {
        return plugin.getConfig().getBoolean("checks." + id() + ".test-only", false);
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean(enabledPath(), true);
    }

    public CheckResult result() {
        return CheckResult.fail(plugin.lang().textOr("check.reason.crystalpredict",
                "hit a crystal before the client could see it"));
    }
}
