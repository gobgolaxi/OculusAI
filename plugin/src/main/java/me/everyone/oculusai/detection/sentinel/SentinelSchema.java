package me.everyone.oculusai.detection.sentinel;

import java.util.List;

public final class SentinelSchema {

    public static final int VERSION = 9;

    public static final List<String> COLUMNS = List.of(
            "sim_vl_60s",
            "sim_max_buf",
            "combat_reach_vl",
            "combat_angle_vl",
            "combat_wall_vl",
            "combat_hitbox_vl",
            "combat_crit_vl",
            "badpackets_vl",
            "packet_order_vl",
            "packet_lag_vl",
            "inv_move_vl",
            "inv_swap_vl",
            "item_delay_vl",
            "autototem_vl",
            "aim_prob_mean",
            "aim_prob_max",
            "aim_prob_ema",
            "crystal_prob_mean",
            "crystal_prob_max",
            "crystal_prob_ema",
            "distinct_checks_60s",
            "cooccurrence_pairs",
            "ping_mean_ms",
            "ping_jitter_ms",
            "tps_min",
            "session_age_s"
    );

    private SentinelSchema() {
    }
}
