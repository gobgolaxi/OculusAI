package me.everyone.oculusai.util.core;

import me.everyone.oculusai.util.config.Config;

public final class Values {

    private Values() {
    }

    public static String probability(Config config, double probability) {
        if (Double.isNaN(probability)) {
            return "<dark_gray><bold>-";
        }
        String colour;
        if (probability < config.suspicion()) {
            colour = "gray";
        } else if (probability < 0.7D) {
            colour = "yellow";
        } else if (probability < 0.9D) {
            colour = "gold";
        } else {
            colour = "red";
        }
        return "<" + colour + "><bold>" + Msg.probability(probability);
    }

    public static String buffer(Config config, double buffer) {
        String colour;
        if (buffer >= config.punishAt()) {
            colour = "red";
        } else if (buffer >= config.alertAt()) {
            colour = "gold";
        } else if (buffer > 0.0D) {
            colour = "green";
        } else {
            colour = "dark_gray";
        }
        return "<" + colour + "><bold>" + Msg.round(buffer, 1);
    }

    public static final int RECENT = 5;

    public static String average(java.util.List<me.everyone.oculusai.util.player.PlayerData.Reading> readings) {
        if (readings.isEmpty()) {
            return "<gray>-";
        }
        int from = Math.max(0, readings.size() - RECENT);
        double total = 0.0D;
        for (int i = from; i < readings.size(); i++) {
            total += readings.get(i).probability();
        }
        double mean = total / (readings.size() - from);
        return "<" + Msg.heatColour(mean) + ">"
                + String.format(java.util.Locale.ROOT, "%.2f", Math.max(0.0D, Math.min(1.0D, mean)));
    }

    public static String recent(java.util.List<me.everyone.oculusai.util.player.PlayerData.Reading> readings) {
        if (readings.isEmpty()) {
            return "<dark_gray>-";
        }
        StringBuilder line = new StringBuilder();
        for (int i = Math.max(0, readings.size() - RECENT); i < readings.size(); i++) {
            double value = readings.get(i).probability();
            if (line.length() > 0) {
                line.append(' ');
            }
            line.append('<').append(Msg.heatColour(value)).append('>').append(shortValue(value));
        }
        return line.toString();
    }

    public static String shortValue(double value) {
        if (!Double.isFinite(value)) {
            return "-";
        }
        double clamped = Math.max(0.0D, Math.min(1.0D, value));
        if (clamped >= 0.995D) {
            return "1.0";
        }
        return String.format(java.util.Locale.ROOT, "%.2f", clamped).substring(1);
    }

    public static String hologramAverage(java.util.List<me.everyone.oculusai.util.player.PlayerData.Reading> readings,
                                         String accent) {
        var recent = readings.subList(Math.max(0, readings.size() - RECENT), readings.size());
        var mean = recent.stream().mapToDouble(me.everyone.oculusai.util.player.PlayerData.Reading::probability)
                .average();
        return mean.isPresent() ? "<" + accent + ">" + percent(mean.getAsDouble())
                : "<dark_gray>--";
    }

    public static String hologramRecent(java.util.List<me.everyone.oculusai.util.player.PlayerData.Reading> readings,
                                        String accent) {
        StringBuilder text = new StringBuilder();
        for (var reading : readings.subList(Math.max(0, readings.size() - RECENT), readings.size())) {
            if (text.length() > 0) text.append(' ');
            String id = reading.modelId().toLowerCase(java.util.Locale.ROOT);
            String label = id.contains("-fusion") ? "Fu" : id.contains("-fast") ? "F" : "Aim";
            text.append('<').append(accent).append('>').append(label).append("<white>")
                    .append(percent(reading.probability()));
        }
        return text.isEmpty() ? "<dark_gray>--" : text.toString();
    }

    private static String percent(double value) {
        return Double.isFinite(value) ? Math.round(Math.max(0.0D, Math.min(1.0D, value)) * 100.0D) + "%"
                : "--";
    }

    public static String inline(Config config, double probability, double buffer) {
        return "<gray>p " + probability(config, probability)
                + " <dark_gray>| <gray>buf " + buffer(config, buffer)
                + "<dark_gray>/<gray>" + Msg.round(config.bufferMax(), 1);
    }
}
