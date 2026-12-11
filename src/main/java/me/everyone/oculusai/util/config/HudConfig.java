package me.everyone.oculusai.util.config;

import me.everyone.oculusai.util.core.Service;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import org.bukkit.configuration.file.YamlConfiguration;

public final class HudConfig implements Service {

    private static final double HOLOGRAM_BASE = 1.15D;
    private static final double MIN_HOLOGRAM_HEIGHT = 2.25D;
    private static final double MAX_HOLOGRAM_HEIGHT = 5.15D;

    static final String COMPACT_FORMAT = "<white><bold>AVG:</bold> %avg% <dark_gray>| %recent%";
    static final String SCORE_BUFFER_FORMAT =
            "<dark_gray>[<white><bold>%probability%</bold><dark_gray>, <%accent%>%buffer%<dark_gray>]";
    static final java.util.List<String> LEGACY_COMPACT_FORMATS = java.util.List.of(
            "<white>%probability% %bar%", "<white>AVG: %avg% <dark_gray>| %recent%",
            "<white>AVG %avg% <dark_gray>| %recent%", SCORE_BUFFER_FORMAT);
    static final String ACTION_BAR_FORMAT = "%arrow% <white>%player% <dark_gray>| <white>%probability% "
            + "<dark_gray>| <white>%buffer%<dark_gray>/<white>%max_buffer%";
    static final String LEGACY_ACTION_BAR_FORMAT = "%arrow% <white>%player% <dark_gray>| <gray>%probability% "
            + "<dark_gray>| <white>%buffer%<dark_gray>/<white>%max_buffer%";

    private final OculusAI plugin;

    private String actionBarFormat = "";
    private List<String> hologramFormat = List.of();
    private int hologramLines = 6;
    private boolean hologramCompact = true;
    private String hologramCompactFormat = "";
    private int staleSeconds = 3;
    private String staleFormat = "";
    private int hologramSeconds = 300;
    private double hologramOffset = 1.1D;

    public HudConfig(OculusAI plugin) {
        this.plugin = plugin;
    }

    public String crystalCompactFormat() {
        return COMPACT_FORMAT.equals(hologramCompactFormat) ? SCORE_BUFFER_FORMAT : hologramCompactFormat;
    }

    @Override
    public void enable() {
        load();
    }

    @Override
    public void reload() {
        load();
    }

    private void load() {
        File file = new File(plugin.getDataFolder(), "probcfg.yml");
        if (!file.isFile()) {
            plugin.saveResource("probcfg.yml", false);
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        String configuredActionBar = config.getString("actionbar", ACTION_BAR_FORMAT);
        actionBarFormat = LEGACY_ACTION_BAR_FORMAT.equals(configuredActionBar)
                ? ACTION_BAR_FORMAT : withoutGroups(configuredActionBar);
        boolean changed = !actionBarFormat.equals(configuredActionBar);
        if (changed) {
            config.set("actionbar", actionBarFormat);
        }
        hologramFormat = config.getStringList("hologram.format").stream()
                .map(HudConfig::withoutGroups).filter(line -> !line.isEmpty()).toList();
        if (hologramFormat.isEmpty()) {
            hologramFormat = List.of(
                    "<gray>⚡ <white>%probability% <dark_gray>| <gray>❤ buffer <white>%buffer%<dark_gray>/<white>%max_buffer%",
                    "<gray>♫ %bar%",
                    "<dark_gray>♬ trend <gray>%trend%",
                    "<dark_gray>☹ %state%",
                    "<dark_gray>♠ windows <white>%windows%");
        }
        hologramLines = Math.max(1, config.getInt("hologram.lines", 5));
        hologramCompact = config.getBoolean("hologram.compact", true);
        hologramCompactFormat = withoutGroups(config.getString("hologram.compact-format", COMPACT_FORMAT));
        if (hologramCompactFormat.isEmpty() || LEGACY_COMPACT_FORMATS.contains(hologramCompactFormat)) {
            hologramCompactFormat = COMPACT_FORMAT;
            config.set("hologram.compact-format", COMPACT_FORMAT);
            changed = true;
        }
        if (changed) {
            try {
                config.save(file);
            } catch (IOException exception) {
                plugin.getLogger().log(Level.WARNING, "Could not update probcfg.yml", exception);
            }
        }
        staleSeconds = Math.max(1, config.getInt("hologram.stale-seconds", 3));
        staleFormat = withoutGroups(config.getString("hologram.stale-format", "&cno analysing"));
        hologramSeconds = Math.max(1, config.getInt("hologram.seconds", 300));
        hologramOffset = config.getDouble("hologram.offset", 1.1D);
    }

    static String withoutGroups(String format) {
        if (!format.contains("%groups%")) {
            return format;
        }
        return format.replaceAll("\\s*(?:<dark_gray>)?[|·]\\s*%groups%", "")
                .replaceAll("%groups%\\s*(?:<dark_gray>)?[|·]\\s*", "")
                .replace("%groups%", "").strip();
    }

    public String actionBarFormat() {
        return actionBarFormat;
    }

    public int hologramLines() {
        return hologramLines;
    }

    public List<String> hologramFormat() {
        return hologramFormat;
    }

    public boolean hologramCompact() {
        return hologramCompact;
    }

    public String hologramCompactFormat() {
        return hologramCompactFormat;
    }

    public long staleMs() {
        return staleSeconds * 1000L;
    }

    public String staleFormat() {
        return staleFormat;
    }

    public int hologramSeconds() {
        return hologramSeconds;
    }

    public double hologramOffset() {
        return hologramOffset;
    }

    public double hologramHeight() {
        return Math.max(MIN_HOLOGRAM_HEIGHT, hologramOffset + HOLOGRAM_BASE);
    }

    public double minHologramHeight() {
        return MIN_HOLOGRAM_HEIGHT;
    }

    public double maxHologramHeight() {
        return MAX_HOLOGRAM_HEIGHT;
    }

    public boolean adjustHologramHeight(double delta) {
        return setHologramHeight(hologramHeight() + delta);
    }

    public boolean setHologramHeight(double height) {
        double clamped = Math.max(MIN_HOLOGRAM_HEIGHT,
                Math.min(MAX_HOLOGRAM_HEIGHT, round2(height)));
        double offset = round2(clamped - HOLOGRAM_BASE);

        File file = new File(plugin.getDataFolder(), "probcfg.yml");
        if (!file.isFile()) {
            plugin.saveResource("probcfg.yml", false);
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not read " + file.getAbsolutePath() + " to change the hologram height",
                    exception);
            return false;
        }

        String value = Double.toString(offset);
        int hologramLine = -1;
        boolean replaced = false;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.strip();
            if (trimmed.equals("hologram:")) {
                hologramLine = i;
                continue;
            }
            if (hologramLine < 0) {
                continue;
            }
            if (!line.isEmpty() && !Character.isWhitespace(line.charAt(0))) {
                break;
            }
            if (trimmed.startsWith("offset:")) {
                int at = line.indexOf("offset:");
                lines.set(i, line.substring(0, at) + "offset: " + value);
                replaced = true;
                break;
            }
        }

        if (!replaced) {
            if (hologramLine < 0) {
                lines.add("");
                lines.add("hologram:");
                hologramLine = lines.size() - 1;
            }
            lines.add(hologramLine + 1, "  offset: " + value);
        }

        try {
            Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not save the hologram height in " + file.getAbsolutePath(), exception);
            return false;
        }
        hologramOffset = offset;
        return true;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0D) / 100.0D;
    }
}
