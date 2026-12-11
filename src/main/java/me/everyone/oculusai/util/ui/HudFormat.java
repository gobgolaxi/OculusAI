package me.everyone.oculusai.util.ui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.core.Values;
import me.everyone.oculusai.util.player.PlayerData;

final class HudFormat {
    private static final long MODE_ALTERNATE_MS = 2_000L;
    private static final String STALE_BODY =
            "<gray>@<gradient:#ffffff:#a1a1aa>%player%</gradient> <dark_gray>[<gray>--<dark_gray>]";

    private HudFormat() {
    }

    static double shownProbability(OculusAI plugin, PlayerData target) {
        return target.displayProbability(!plugin.detection().mathEnabled());
    }

    private static boolean showCrystal(PlayerData target, long staleMs) {
        boolean aimActive = target.analysing(staleMs);
        boolean crystalActive = target.crystal().analysing(staleMs);
        if (crystalActive && !aimActive) {
            return true;
        }
        if (crystalActive && aimActive) {
            return ((System.currentTimeMillis() / MODE_ALTERNATE_MS) & 1L) == 1L;
        }
        return false;
    }

    private static String modePrefix(OculusAI plugin, boolean crystal) {
        if (crystal) {
            return "<dark_gray>[<gradient:#c084fc:#38bdf8>Crystal</gradient><dark_gray>] ";
        }
        var theme = plugin.theme().current();
        return "<dark_gray>[<gradient:" + theme.primary() + ":" + theme.secondary() + ">Aim</gradient><dark_gray>] ";
    }

    private static String collectingLine(OculusAI plugin, PlayerData target, boolean crystal) {
        int have = crystal ? target.crystal().currentTicks() : target.windowSampleCount();
        int need = crystal ? me.everyone.oculusai.detection.crystal.CrystalSchema.WINDOW : plugin.config().windowTicks();
        have = Math.min(have, need);
        String prefix = modePrefix(plugin, crystal);
        return Msg.parse(prefix
                + "<gray>@<gradient:#ffffff:#a1a1aa>" + target.name() + "</gradient> "
                + "<dark_gray>[<white><bold>" + have + "</bold><dark_gray>/<gray>" + need
                + " " + collectingText(plugin) + "<dark_gray>]");
    }

    private static String collectingText(OculusAI plugin) {
        var theme = plugin.theme().current();
        return "<gradient:" + theme.primary() + ":" + theme.secondary() + ">collecting</gradient>";
    }

    static String actionBarForTarget(OculusAI plugin, PlayerData target) {
        if (target.recording()) {
            return collectingLine(plugin, target, false);
        }
        if (target.crystal().recording()) {
            return collectingLine(plugin, target, true);
        }
        long staleMs = plugin.hudConfig().staleMs();
        boolean crystal = showCrystal(target, staleMs);
        String prefix = modePrefix(plugin, crystal);
        if (crystal) {
            return Msg.parse(prefix + plugin.hudConfig().actionBarFormat(),
                    crystalPlaceholders(plugin, target));
        }
        double fraction = target.buffer() / plugin.config().bufferMax();
        if (!target.analysing(staleMs)) {
            return Msg.parse(prefix + STALE_BODY,
                    placeholders(plugin, target, fraction, 10, Map.of("trend", "-----")));
        }
        return Msg.parse(prefix + plugin.hudConfig().actionBarFormat(),
                placeholders(plugin, target, fraction, 10, null));
    }

    static String compactActionBarForTarget(OculusAI plugin, PlayerData target) {
        if (target.recording()) {
            return collectingLine(plugin, target, false);
        }
        if (target.crystal().recording()) {
            return collectingLine(plugin, target, true);
        }
        long staleMs = plugin.hudConfig().staleMs();
        boolean crystal = showCrystal(target, staleMs);
        String prefix = modePrefix(plugin, crystal);
        if (crystal) {
            return Msg.parse(prefix + plugin.hudConfig().actionBarFormat(),
                    crystalPlaceholders(plugin, target));
        }
        double fraction = target.buffer() / plugin.config().bufferMax();
        if (!target.analysing(staleMs)) {
            return Msg.parse(prefix + STALE_BODY,
                    placeholders(plugin, target, fraction, 10, Map.of("trend", "-----")));
        }
        return Msg.parse(prefix + plugin.hudConfig().actionBarFormat(),
                placeholders(plugin, target, fraction, 10,
                        Map.of("trend", compactHistory(target.bufferHistory()))));
    }

    static String multiTargetActionBar(OculusAI plugin, List<PlayerData> targets) {
        StringBuilder builder = new StringBuilder();
        boolean first = true;
        long staleMs = plugin.hudConfig().staleMs();
        String accent = plugin.theme().current().accent();
        for (PlayerData target : targets) {
            if (target == null) {
                continue;
            }
            if (!first) {
                builder.append("  ");
            }
            if (target.recording() || target.crystal().recording()) {
                boolean recCrystal = target.crystal().recording();
                int have = Math.min(
                        recCrystal ? target.crystal().currentTicks() : target.windowSampleCount(),
                        recCrystal ? me.everyone.oculusai.detection.crystal.CrystalSchema.WINDOW : plugin.config().windowTicks());
                int need = recCrystal ? me.everyone.oculusai.detection.crystal.CrystalSchema.WINDOW : plugin.config().windowTicks();
                builder.append(modePrefix(plugin, recCrystal));
                builder.append("<gray>@<gradient:#ffffff:#a1a1aa>").append(target.name()).append("</gradient> ");
                builder.append("<dark_gray>[<white><bold>").append(have)
                        .append("</bold><dark_gray>/<gray>").append(need)
                        .append(" ").append(collectingText(plugin)).append("<dark_gray>]");
                first = false;
                continue;
            }
            boolean crystal = showCrystal(target, staleMs);
            builder.append(modePrefix(plugin, crystal));
            builder.append("<gray>@<gradient:#ffffff:#a1a1aa>").append(target.name()).append("</gradient> ");
            if (crystal) {
                double prob = target.crystal().probability();
                double buf = target.crystal().buffer();
                builder.append("<dark_gray>[<white><bold>")
                        .append(Msg.probability(prob))
                        .append("</bold><dark_gray>, <").append(accent).append(">")
                        .append(Msg.round(buf, 1))
                        .append("<dark_gray>]");
            } else if (!target.analysing(staleMs)) {
                builder.append("<dark_gray>[<gray>--<dark_gray>]");
            } else {
                builder.append("<dark_gray>[<white><bold>")
                        .append(Msg.probability(shownProbability(plugin, target)))
                        .append("</bold><dark_gray>, <").append(accent).append(">")
                        .append(Msg.round(target.buffer(), 1))
                        .append("<dark_gray>]");
            }
            first = false;
        }
        return Msg.parse(builder.toString());
    }

    private static Map<String, String> crystalPlaceholders(OculusAI plugin, PlayerData target) {
        var theme = plugin.theme().current();
        double prob = target.crystal().probability();
        double buf = target.crystal().buffer();
        double maxBuf = plugin.config().bufferMax();
        double fraction = Math.max(0.0D, Math.min(1.0D, buf / maxBuf));
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("bar", Msg.bar(fraction, 10));
        placeholders.put("arrow", "<dark_gray>\u25ac");
        placeholders.put("probability", Double.isFinite(prob) ? Msg.probability(prob) : "--");
        placeholders.put("avg", Double.isFinite(prob) ? Msg.probability(prob) : "--");
        placeholders.put("recent", "");
        placeholders.put("buffer", Msg.round(buf, 1));
        placeholders.put("max_buffer", Msg.round(maxBuf, 0));
        placeholders.put("player", target.name());
        placeholders.put("primary", theme.primary());
        placeholders.put("secondary", theme.secondary());
        placeholders.put("accent", theme.accent());
        placeholders.put("accent_soft", theme.accentSoft());
        placeholders.put("trend", "-----");
        return placeholders;
    }

    static List<String> hologramLines(OculusAI plugin, PlayerData target, boolean compact) {
        if (compact) {
            return List.of(compactLine(plugin, target));
        }
        double bufferMax = plugin.config().bufferMax();
        double fraction = target.buffer() / bufferMax;
        String trend = historyDigits(bufferMax, target.bufferHistory(), 5, false);
        if (trend.isEmpty()) {
            trend = "-";
        }
        String state = target.analysing(plugin.hudConfig().staleMs())
                ? "live reading"
                : (target.windowsAnalysed() == 0 ? "&cno analysing &7(waiting for combat)"
                                                 : "&cno analysing");

        int max = Math.max(1, plugin.hudConfig().hologramLines());
        List<String> lines = new ArrayList<>(max);
        for (String format : plugin.hudConfig().hologramFormat()) {
            if (lines.size() >= max) {
                break;
            }
            lines.add(Msg.parse(format, aimHologramPlaceholders(plugin, target, fraction, 12, Map.of(
                    "trend", trend,
                    "windows", Integer.toString(target.windowsAnalysed()),
                    "state", state))));
        }
        while (lines.size() < max) {
            lines.add(Msg.parse("<dark_gray>"));
        }
        return lines;
    }

    static String compactLine(OculusAI plugin, PlayerData target) {
        long staleMs = plugin.hudConfig().staleMs();
        if (showCrystal(target, staleMs)) {
            return Msg.parse(modePrefix(plugin, true) + plugin.hudConfig().crystalCompactFormat(),
                    crystalPlaceholders(plugin, target));
        }
        double fraction = target.buffer() / plugin.config().bufferMax();
        if (!target.analysing(staleMs)) {
            return Msg.parse(plugin.hudConfig().staleFormat(),
                    placeholders(plugin, target, fraction, 10, Map.of("trend", "-----")));
        }
        return Msg.parse(plugin.hudConfig().hologramCompactFormat(),
                aimHologramPlaceholders(plugin, target, fraction, 10,
                        Map.of("trend", compactHistory(target.bufferHistory()))));
    }

    private static Map<String, String> aimHologramPlaceholders(OculusAI plugin, PlayerData target,
                                                               double fraction, int width, Map<String, String> extra) {
        var readings = target.readings();
        var values = placeholders(plugin, target, fraction, width, extra);
        String accent = plugin.theme().current().accent();
        values.put("avg", Values.hologramAverage(readings, accent));
        values.put("recent", Values.hologramRecent(readings, accent));
        return values;
    }

    static String arrow(PlayerData target) {
        List<Double> history = target.bufferHistory();
        if (history.size() < 2) {
            return "<dark_gray>\u25ac";
        }
        double last = history.get(history.size() - 1);
        double previous = history.get(history.size() - 2);
        if (last > previous + 0.01D) {
            return "<red>\u25b2";
        }
        if (last < previous - 0.01D) {
            return "<green>\u25bc";
        }
        return "<dark_gray>\u25ac";
    }

    static String compactHistory(List<Double> history) {
        StringBuilder builder = new StringBuilder(5);
        int start = Math.max(0, history.size() - 5);
        for (int i = start; i < history.size(); i++) {
            int digit = Math.min(9, Math.max(0, (int) Math.round(history.get(i))));
            builder.append(digit);
        }
        while (builder.length() < 5) {
            builder.insert(0, '-');
        }
        if (builder.length() > 5) {
            return builder.substring(builder.length() - 5);
        }
        return builder.toString();
    }

    static String historyDigits(double bufferMax, List<Double> history, int count, boolean padded) {
        if (history.size() <= 1) {
            return padded ? "-----" : "";
        }
        int start = Math.max(0, history.size() - (count + 1));
        StringBuilder builder = new StringBuilder();
        for (int i = start; i < history.size() - 1; i++) {
            double value = history.get(i);
            double fraction = value / bufferMax;
            if (builder.length() > 0) {
                builder.append(padded ? "" : "<dark_gray> ");
            }
            builder.append("<").append(historyColour(fraction)).append(">");
            builder.append(Math.min(9, Math.max(0, (int) Math.round(value))));
        }
        if (padded) {
            while (builder.length() < count) {
                builder.append("-");
            }
        }
        return builder.toString();
    }

    static Map<String, String> placeholders(OculusAI plugin, PlayerData target, double fraction,
                                            int barWidth, Map<String, String> extra) {
        var theme = plugin.theme().current();
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("bar", Msg.bar(fraction, barWidth));
        placeholders.put("arrow", arrow(target));
        placeholders.put("probability", Msg.probability(shownProbability(plugin, target)));
        var readings = target.readings();
        placeholders.put("avg", Values.average(readings));
        placeholders.put("recent", Values.recent(readings));
        placeholders.put("buffer", Msg.round(target.buffer(), 1));
        placeholders.put("max_buffer", Msg.round(plugin.config().bufferMax(), 0));
        placeholders.put("player", target.name());
        placeholders.put("primary", theme.primary());
        placeholders.put("secondary", theme.secondary());
        placeholders.put("accent", theme.accent());
        placeholders.put("accent_soft", theme.accentSoft());
        if (extra != null) {
            placeholders.putAll(extra);
        }
        return placeholders;
    }

    static String historyColour(double fraction) {
        if (fraction >= 0.66D) {
            return "#ff5a5a";
        }
        if (fraction >= 0.33D) {
            return "#ffd25e";
        }
        return "#67f08a";
    }
}
