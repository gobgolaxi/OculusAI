package me.everyone.oculusai.detection.sentinel;

import java.util.List;

public final class SentinelSchema {

    public static final int VERSION = 9;
    public static final int MIN_VERDICT_WINDOWS = 3;

    public static final List<String> COLUMNS = List.of(
            "sim_flags_30s", "sim_flags_120s", "sim_max_offset",
            "combat_flags_30s", "combat_flags_120s",
            "badpackets_flags_30s", "badpackets_flags_120s",
            "packetorder_flags_30s", "packetorder_flags_120s",
            "player_flags_30s", "player_flags_120s",
            "total_flags_30s", "total_flags_120s",
            "distinct_categories_30s", "distinct_categories_120s",
            "min_cross_category_ms", "vl_rate_per_min",
            "aim_prob_current", "aim_prob_max", "aim_buffer",
            "crystal_prob_current", "crystal_buffer",
            "ping_ms", "ping_jitter_ms"
    );

    private SentinelSchema() {
    }
}
