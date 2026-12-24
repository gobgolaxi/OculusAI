package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;

record EventReports(BiFunction<String, JsonObject, CompletableFuture<JsonObject>> post) {
    private static JsonObject detection(String player, String uuid, double probability,
                                        double buffer, String detail) {
        JsonObject body = new JsonObject();
        body.addProperty("player", player);
        body.addProperty("uuid", uuid);
        body.addProperty("probability", probability);
        body.addProperty("buffer", buffer);
        body.addProperty("detail", detail);
        return body;
    }

    public CompletableFuture<JsonObject> reportKick(String player, String uuid,
                                                   double probability, double buffer,
                                                   String detail) {
        JsonObject body = detection(player, uuid, probability, buffer, detail);
        return post.apply("/events/kick", body);
    }

    public CompletableFuture<JsonObject> reportAlert(String player, String uuid,
                                                     double probability, double buffer, String detail,
                                                     boolean notifyWebhook) {
        JsonObject body = detection(player, uuid, probability, buffer, detail);
        body.addProperty("notify_webhook", notifyWebhook);
        return post.apply("/events/alert", body);
    }

    public CompletableFuture<JsonObject> reportPlayer(String player, String uuid,
                                                      String detail, String by) {
        JsonObject body = new JsonObject();
        body.addProperty("player", player);
        body.addProperty("uuid", uuid);
        body.addProperty("detail", detail);
        body.addProperty("by", by);
        return post.apply("/events/report", body);
    }
}
