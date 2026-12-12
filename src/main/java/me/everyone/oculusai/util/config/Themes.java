package me.everyone.oculusai.util.config;

import me.everyone.oculusai.util.core.Service;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.bukkit.configuration.ConfigurationSection;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Msg;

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
        String id = plugin.getConfig().getString("theme.name", "aurora");
        current = themes.getOrDefault(id, themes.get("aurora"));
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
        themes.put("aurora", new Theme("aurora", "#8e7bff", "#5b9dff", "#8e7bff", "#b8a9ff"));
        themes.put("ember", new Theme("ember", "#ff5c5c", "#ff944d", "#ff7854", "#ffb08a"));
        themes.put("ocean", new Theme("ocean", "#38bdf8", "#0284c7", "#38bdf8", "#7dd3fc"));
        themes.put("rose", new Theme("rose", "#ff4d8d", "#ff85b3", "#ff669e", "#ffb3cf"));
        themes.put("mint", new Theme("mint", "#10b981", "#34d399", "#34d399", "#6ee7b7"));
        themes.put("midnight", new Theme("midnight", "#60a5fa", "#3b82f6", "#60a5fa", "#93c5fd"));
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
            "<gradient:%primary%:%secondary%>&lOCULUS</gradient>"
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
                .replace("<bold>O<bold>C<bold>U<bold>L<bold>U<bold>S", "&lOCULUS")
                .replace("%primary%", current.primary())
                .replace("%secondary%", current.secondary())
                .replace("%accent%", current.accent())
                .replace("%accent_soft%", current.accentSoft()));
    }
}
