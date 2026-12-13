package me.everyone.oculusai.util.network;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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

    private UploadQueue.Batch batch(List<double[]> context, List<double[]> ticks) {
        return new UploadQueue.Batch("legit", "player", "uuid", List.of("scale"),
                List.of(new double[]{1.0}, new double[]{2.0}), true, "plugin", null, context,
                7, ticks, List.of("aim_error"));
    }
}
