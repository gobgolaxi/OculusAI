package me.everyone.oculusai.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import me.everyone.oculusai.detection.sample.RotationWindowCodec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapturePayloadTest {

    @Test
    @DisplayName("a window that was never scored becomes null, not an exception")
    void unscoredWindowsBecomeNull() {
        List<double[]> context = List.of(
                new double[]{Double.NaN, Double.NaN},
                new double[]{0.93, 7.5});

        JsonObject payload = CapturePayload.encode(batch(context, List.of(
                new double[]{-1.0}, new double[]{2.0})));
        JsonArray scores = payload.getAsJsonArray("scores");
        JsonArray buffers = payload.getAsJsonArray("buffers");

        assertEquals(2, scores.size());
        assertTrue(scores.get(0).isJsonNull());
        assertEquals(0.93, scores.get(1).getAsDouble(), 1e-9);
        assertTrue(buffers.get(0).isJsonNull());
        assertEquals(7.5, buffers.get(1).getAsDouble(), 1e-9);
        assertEquals("[[-1.0],[2.0]]", payload.getAsJsonArray("ticks").toString());
        assertFalse(payload.has("aim_timing"));
        assertEquals("[\"aim_error\"]", payload.getAsJsonArray("tick_channels").toString());
    }

    @Test
    @DisplayName("a capture of nothing but unscored windows serialises")
    void allUnscoredSerialises() {
        List<double[]> context = List.of(
                new double[]{Double.NaN, Double.NaN},
                new double[]{Double.NaN, Double.NaN});

        JsonObject payload = CapturePayload.encode(batch(context, List.of()));
        assertFalse(payload.has("scores"));
        assertFalse(payload.has("buffers"));
        assertFalse(payload.has("ticks"));
        assertFalse(payload.has("tick_channels"));
        assertEquals("[[1.0],[2.0]]", payload.getAsJsonArray("samples").toString());
    }

    @Test
    void partialColumnsAreOmitted() {
        JsonObject payload = CapturePayload.encode(batch(
                List.of(new double[]{0.5, 2.0}), List.of(new double[]{1.0})));
        assertFalse(payload.has("scores"));
        assertFalse(payload.has("buffers"));
        assertFalse(payload.has("ticks"));
        assertFalse(payload.has("tick_channels"));
    }

    @Test
    void successfulHttpResponseMustConfirmTheSameCapture() {
        var id = java.util.UUID.randomUUID();
        var body = new JsonObject();
        var result = new ApiClient.CaptureResult(200, body, "");
        assertFalse(result.confirms(id));
        body.addProperty("capture_id", java.util.UUID.randomUUID().toString());
        assertFalse(result.confirms(id));
        body.addProperty("capture_id", id.toString());
        assertTrue(result.confirms(id));
    }

    @Test
    void localDatasetKeepsTheCapturePayloadOutsideTheRetryQueue(@TempDir Path root) throws IOException {
        var batch = batch(List.of(new double[]{0.93, 7.5}, new double[]{Double.NaN, Double.NaN}),
                          List.of(new double[]{-1.0}, new double[]{2.0}));
        var payload = CapturePayload.encode(batch);
        var path = UploadQueue.writeCapture(root.resolve(UploadQueue.LOCAL_FOLDER), batch, payload);

        assertEquals(root.resolve("datasets"), path.getParent());
        assertEquals(payload.toString(), Files.readString(path));
        assertFalse(Files.exists(root.resolve("unsent")));
        try (var files = Files.list(path.getParent())) {
            assertEquals(1, files.count());
        }
    }

    @Test
    void timingStaysAlignedAcrossBothSchemasWithoutRelabellingOrChangingTickWidth() {
        for (int schema : List.of(6, 7)) {
            var batch = new UploadQueue.Batch("cheater", "player", "uuid", List.of("scale"),
                    List.of(new double[]{1.0}, new double[]{2.0}), true, "plugin", null, List.of(),
                    schema, List.of(timed(50, 50), timed(241, 5)), RotationWindowCodec.CHANNELS);
            JsonObject payload = CapturePayload.encode(batch);
            assertEquals("cheater", payload.get("label").getAsString());
            assertEquals(RotationWindowCodec.CHANNELS.size(), payload.getAsJsonArray("tick_channels").size());
            assertEquals(3 * RotationWindowCodec.CHANNELS.size(), payload.getAsJsonArray("ticks").get(0).getAsJsonArray().size());
            assertEquals(1, payload.getAsJsonArray("feature_names").size());
            var timing = payload.getAsJsonArray("aim_timing");
            assertEquals(2, timing.size());
            var clean = timing.get(0).getAsJsonObject();
            assertEquals(50, clean.get("max_gap_ms").getAsInt());
            assertFalse(clean.get("diagnostic_only").getAsBoolean());
            var lag = timing.get(1).getAsJsonObject();
            assertEquals(241, lag.get("max_gap_ms").getAsInt());
            assertEquals(1, lag.get("stalls").getAsInt());
            assertEquals(1, lag.get("catchups").getAsInt());
            assertTrue(lag.get("near_attack").getAsBoolean());
            assertTrue(lag.get("diagnostic_only").getAsBoolean());
        }
    }

    private double[] timed(int gap, int following) {
        int stride = RotationWindowCodec.CHANNELS.size();
        double[] flat = new double[stride * 3];
        flat[15] = 1000;
        flat[stride + 15] = gap;
        flat[stride * 2 + 15] = following;
        flat[stride * 2 + 2] = 1;
        return flat;
    }

    private UploadQueue.Batch batch(List<double[]> context, List<double[]> ticks) {
        return new UploadQueue.Batch("legit", "player", "uuid", List.of("scale"),
                List.of(new double[]{1.0}, new double[]{2.0}), true, "plugin", null, context,
                7, ticks, List.of("aim_error"));
    }
}
