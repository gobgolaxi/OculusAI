package me.everyone.oculusai.config;

import me.everyone.oculusai.core.Service;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.text.Msg;

public final class Themes implements Service {

    public record Theme(String id, String primary, String secondary, String accent, String accentSoft) {
    }

    private final OculusAI plugin;
    private static final Pattern THEME_ID = Pattern.compile("[a-z0-9][a-z0-9_-]{0,31}");
    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private volatile List<Theme> available = List.of();
    private volatile Theme current;

    public Themes(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        load();
    }

    @Override
    public void reload() {
        load();
    }

    private synchronized void load() {
        Map<String, Theme> themes = new LinkedHashMap<>();
        registerDefaults(themes);
        ConfigurationSection custom = plugin.getConfig().getConfigurationSection("theme.custom");
        if (custom != null) {
            for (String id : custom.getKeys(false)) {
                ConfigurationSection entry = custom.getConfigurationSection(id);
                Theme theme = entry == null ? null : readTheme(id, entry);
                if (theme == null || themes.containsKey(id)) {
                    plugin.getLogger().warning("Skipping invalid or reserved custom theme ID: "
                            + id.replaceAll("[^a-zA-Z0-9_-]", "?"));
                    continue;
                }
                themes.put(id, theme);
            }
        }
        String id = plugin.getConfig().getString("theme.name", "blue");
        String selected = switch (id) {
            case "ocean", "midnight" -> "blue";
            case "rose" -> "red";
            case "ember" -> "orange";
            case "mint" -> "turquoise";
            case "aurora" -> "purple";
            default -> id;
        };
        current = themes.getOrDefault(selected, themes.get("blue"));
        available = List.copyOf(themes.values());
    }

    private static Theme readTheme(String id, ConfigurationSection entry) {
        if (!THEME_ID.matcher(id).matches()) return null;

        String primary = entry.getString("primary", "");
        String secondary = entry.getString("secondary", "");
        String accent = entry.getString("accent", primary);
        String accentSoft = entry.getString("accent-soft", secondary);
        if (!validColor(primary) || !validColor(secondary)
                || !validColor(accent) || !validColor(accentSoft)) return null;

        return new Theme(id, primary, secondary, accent, accentSoft);
    }

    private static boolean validColor(String color) {
        return HEX_COLOR.matcher(color).matches();
    }

    private static void registerDefaults(Map<String, Theme> themes) {
        themes.put("blue", new Theme("blue", "#C6C4FF", "#5B55FA", "#5B55FA", "#C6C4FF"));
        themes.put("red", new Theme("red", "#FFC4CC", "#FA556B", "#FA556B", "#FFC4CC"));
        themes.put("orange", new Theme("orange", "#FFE0C4", "#FA9055", "#FA9055", "#FFE0C4"));
        themes.put("turquoise", new Theme("turquoise", "#C4FFF4", "#35CBB6", "#35CBB6", "#C4FFF4"));
        themes.put("purple", new Theme("purple", "#E5C4FF", "#A355FA", "#A355FA", "#E5C4FF"));
    }

    public Theme current() {
        return current;
    }

    public List<Theme> themes() {
        return available;
    }

    public synchronized Theme cycle() {
        List<Theme> ordered = themes();
        int index = Math.max(0, ordered.indexOf(current));
        Theme next = ordered.get((index + 1) % ordered.size());
        plugin.getConfig().set("theme.name", next.id());
        plugin.saveConfig();
        current = next;
        return current;
    }

    public String title(String suffix) {
        String name = "<gradient:" + current.primary() + ":" + current.secondary()
                + ">OculusAI</gradient>";
        return Msg.parse(suffix.isEmpty() ? name : name + " <dark_gray>| <white>" + suffix);
    }

    public String resolveAccent(String value) {
        if (value == null || current == null) {
            return value;
        }
        return value
                .replace("</accent>", "")
                .replace("<accent>", "<" + current.accent() + ">");
    }

    public String accent(String text) {
        return Msg.parse("<" + current.accent() + ">" + text);
    }

    public String accentSoft(String text) {
        return Msg.parse("<" + current.accentSoft() + ">" + text);
    }

    private static final String CHAT_PREFIX =
            "<gradient:%primary%:%secondary%>Oculus</gradient>"
                    + "<reset> <white>» ";

    public String chatPrefix() {
        return prefix(CHAT_PREFIX);
    }

    public String prefix(String template) {
        if (template == null || template.isBlank() || !template.contains("%primary%")
                || template.equals("<gradient:%primary%:%secondary%>OculusAI</gradient> <dark_gray>| <white>")) {
            template = CHAT_PREFIX;
        }
        return Msg.parse(template
                .replace("<bold>O<bold>C<bold>U<bold>L<bold>U<bold>S", "Oculus")
                .replace("&lOCULUS", "Oculus")
                .replace("%primary%", current.primary())
                .replace("%secondary%", current.secondary())
                .replace("%accent%", current.accent())
                .replace("%accent_soft%", current.accentSoft()));
    }
}
