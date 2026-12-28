package me.everyone.oculusai.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.List;
import me.everyone.oculusai.detection.aim.AimTiming;
import me.everyone.oculusai.detection.feature.FeatureSchemas;
import me.everyone.oculusai.detection.sample.RotationWindowCodec;

final class CapturePayload {

    private CapturePayload() {}

    static JsonObject encode(UploadQueue.Batch batch) {
        List<double[]> rows = batch.rows();
        List<double[]> context = batch.context();
        List<double[]> ticks = batch.ticks();
        JsonObject body = new JsonObject();
        body.addProperty("label", batch.label());
        body.addProperty("player", batch.player());
        body.addProperty("uuid", batch.uuid());
        body.addProperty("enabled", batch.enabled());
        body.addProperty("source", batch.source());
        body.addProperty("person", batch.person() == null ? "" : batch.person());
        body.addProperty("subtype", batch.subtype() == null ? "" : batch.subtype());
        body.addProperty("feature_version", batch.featureVersion());

        if (context != null && context.size() == rows.size() && anyScored(context)) {
            body.add("scores", column(context, 0));
            body.add("buffers", column(context, 1));
        }

        JsonArray names = new JsonArray();
        batch.featureNames().forEach(names::add);
        body.add("feature_names", names);

        JsonArray samples = new JsonArray();
        for (double[] row : rows) {
            JsonArray sample = new JsonArray();
            for (double value : row) {
                sample.add(value);
            }
            samples.add(sample);
        }
        body.add("samples", samples);

        if (ticks != null && !ticks.isEmpty() && ticks.size() == rows.size()) {
            JsonArray windows = new JsonArray();
            for (double[] window : ticks) {
                JsonArray flat = new JsonArray();
                for (double value : window) {
                    flat.add(value);
                }
                windows.add(flat);
            }
            body.add("ticks", windows);
            JsonArray channels = new JsonArray();
            batch.tickChannels().forEach(channels::add);
            body.add("tick_channels", channels);
            if (FeatureSchemas.known(batch.featureVersion())
                    && RotationWindowCodec.CHANNELS.equals(batch.tickChannels())) {
                addTiming(body, ticks);
            }
        }

        body.addProperty("capture_id", batch.captureId().toString());
        return body;
    }

    // Optional side data: preserve the trained column order and all 16 raw tick channels.
    private static void addTiming(JsonObject body, List<double[]> ticks) {
        JsonArray timing = new JsonArray();
        for (double[] flat : ticks) {
            AimTiming profile = AimTiming.fromTicks(flat);
            if (profile == null) {
                return; // A legacy/incomplete batch must never acquire misaligned labels.
            }
            JsonObject row = new JsonObject();
            row.addProperty("max_gap_ms", profile.maxGapMs());
            row.addProperty("stalls", profile.stalls());
            row.addProperty("catchups", profile.catchups());
            row.addProperty("near_attack", profile.nearAttack());
            row.addProperty("diagnostic_only", profile.diagnosticOnly());
            timing.add(row);
        }
        body.add("aim_timing", timing);
    }

    private static JsonArray column(List<double[]> context, int index) {
        JsonArray array = new JsonArray();
        for (double[] pair : context) {
            if (Double.isNaN(pair[index])) {
                array.add((Number) null);
            } else {
                array.add(pair[index]);
            }
        }
        return array;
    }

    private static boolean anyScored(List<double[]> context) {
        for (double[] pair : context) {
            if (!Double.isNaN(pair[0])) {
                return true;
            }
        }
        return false;
    }
}
