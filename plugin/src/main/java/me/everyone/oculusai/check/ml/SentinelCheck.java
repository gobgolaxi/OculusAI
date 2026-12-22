package me.everyone.oculusai.check.ml;

import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.detection.sentinel.SentinelVerdict;
import me.everyone.oculusai.player.PlayerData;

public final class SentinelCheck implements PlayerCheck {

    private static final double ALERT_THRESHOLD = 0.85D;

    private final OculusAI plugin;

    public SentinelCheck(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public String id() {
        return "sentinel";
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean(enabledPath(), true);
    }

    @Override
    public CheckResult test(PlayerData data) {
        if (!enabled()) {
            return CheckResult.pass();
        }
        SentinelVerdict verdict = data.sentinelVerdict();
        if (verdict == null || verdict.probability() < ALERT_THRESHOLD) {
            return CheckResult.pass();
        }
        String reasons = verdict.reasonsSummary();
        String detail = String.format(java.util.Locale.ROOT,
                "Sentinel %s (%.0f%%) [%s]",
                verdict.label(), verdict.probability() * 100.0D, reasons);
        return CheckResult.fail(detail);
    }
}
