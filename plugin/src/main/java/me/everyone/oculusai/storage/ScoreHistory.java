package me.everyone.oculusai.storage;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayDeque;
import java.util.List;

final class ScoreHistory {
    private static final int LIMIT = 240;
    private final ArrayDeque<Double> values = new ArrayDeque<>();

    void add(double value) {
        if (!Double.isFinite(value)) return;
        if (values.size() == LIMIT) values.removeFirst();
        values.addLast(value);
    }

    List<Double> snapshot() {
        return List.copyOf(values);
    }

    void read(JsonObject root, String key) {
        values.clear();
        if (!root.has(key) || !root.get(key).isJsonArray()) return;
        for (var item : root.getAsJsonArray(key)) {
            if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isNumber()) {
                add(item.getAsDouble());
            }
        }
    }

    static JsonArray encode(List<Double> scores) {
        JsonArray array = new JsonArray();
        scores.forEach(array::add);
        return array;
    }
}
