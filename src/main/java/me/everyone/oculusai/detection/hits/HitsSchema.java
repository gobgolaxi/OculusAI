package me.everyone.oculusai.detection.hits;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class HitsSchema {

    public static final int SCHEMA = 10;

    public static final List<String> FEATURES = List.of(
            "entry_click_mean_ms",
            "entry_click_std_ms",
            "entry_click_min_ms",
            "entry_click_p25_ms",
            "fast_entry_share",
            "zero_tick_entry_share",
            "hit_aim_err_mean",
            "hit_aim_err_std",
            "pre_hit_err_drop",
            "hit_interval_mean_ms",
            "hit_interval_std_ms",
            "hit_interval_cv",
            "cooldown_mean",
            "cooldown_std",
            "full_charge_share",
            "crit_share",
            "crit_fall_std",
            "target_speed_mean",
            "moving_target_share",
            "hit_count",
            "miss_swing_ratio",
            "entry_click_iqr_ms",
            "sprint_reset_share",
            "sprint_reset_std_ticks"
    );

    public static final int WIDTH = FEATURES.size();

    private HitsSchema() {
    }

    public static Map<String, Double> toMap(double[] values) {
        Map<String, Double> map = new LinkedHashMap<>(WIDTH * 2);
        for (int i = 0; i < WIDTH; i++) {
            double v = i < values.length && Double.isFinite(values[i]) ? values[i] : 0.0D;
            map.put(FEATURES.get(i), v);
        }
        return map;
    }
}
