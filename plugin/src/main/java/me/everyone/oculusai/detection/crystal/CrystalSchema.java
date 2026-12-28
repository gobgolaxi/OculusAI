package me.everyone.oculusai.detection.crystal;

import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.detection.sample.RotationWindowCodec;

public final class CrystalSchema {

    public static final int VERSION = 8;

    public static final int PRE = 20;
    public static final int POST = 10;
    public static final int WINDOW = PRE + POST;

    public static final List<String> CRYSTAL_CHANNELS = List.of(
            "crystal_placed",
            "crystal_broken",
            "crystal_angle",
            "crystal_distance",
            "ticks_since_place",
            "ticks_since_break",
            "slot_switched",
            "damage_dealt",
            "damage_taken",
            "totem_popped",
            "blast_angle",
            "blast_distance",
            "anchor_placed",
            "anchor_charged",
            "anchor_exploded",
            "unseen_hit");

    public static final List<String> TICK_CHANNELS = channels();

    public static final List<String> COLUMNS = List.of(
            "crystal_places",
            "crystal_breaks",
            "place_to_break_min",
            "place_angle_max",
            "break_angle_max",
            "slot_switches",
            "damage_dealt",
            "damage_taken",
            "totem_pops",
            "anchor_charges",
            "anchor_explosions",
            "blast_angle_mean",
            "unseen_hits");

    private static List<String> channels() {
        List<String> all = new ArrayList<>(RotationWindowCodec.CHANNELS);
        all.addAll(CRYSTAL_CHANNELS);
        return List.copyOf(all);
    }

    private CrystalSchema() {
    }
}
