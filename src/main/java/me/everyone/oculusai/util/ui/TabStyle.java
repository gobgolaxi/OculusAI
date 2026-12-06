package me.everyone.oculusai.util.ui;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.config.Themes.Theme;
import org.bukkit.plugin.Plugin;

public final class TabStyle {
    private static final String LOGO = "%oculusai-logo%";
    private static final String TITLE = "%oculusai-tab-title%";
    private static final String SITE = "%oculusai-tab-site%";
    private static final String NAME = "OculusAI";
    private static final int FRAME_MS = 150;

    private TabStyle() {}

    public static Runnable register(OculusAI plugin) {
        Plugin tab = plugin.getServer().getPluginManager().getPlugin("TAB");
        if (tab == null || !tab.isEnabled()) {
            return () -> {};
        }
        try {
            ClassLoader loader = tab.getClass().getClassLoader();
            Class<?> api = loader.loadClass("me.neznamy.tab.api.TabAPI");
            Class<?> managerType = loader.loadClass("me.neznamy.tab.api.placeholder.PlaceholderManager");
            Method playerId = loader.loadClass("me.neznamy.tab.api.TabPlayer").getMethod("getUniqueId");
            Object manager = api.getMethod("getPlaceholderManager").invoke(api.getMethod("getInstance").invoke(null));
            Method unregister = managerType.getMethod("unregisterPlaceholder", String.class);
            Function<Object, String> logo = player -> {
                try {
                    return plugin.resourcePack().logo((UUID) playerId.invoke(player)).replace('§', '&');
                } catch (ReflectiveOperationException error) {
                    return "";
                }
            };
            Method registerServer = managerType.getMethod(
                    "registerServerPlaceholder", String.class, int.class, Supplier.class);
            Map<String, List<String>> frames = plugin.theme().themes().stream()
                    .collect(Collectors.toMap(Theme::id, TabStyle::frames));
            Supplier<String> title = () -> {
                List<String> animation = frames.get(plugin.theme().current().id());
                int index = Math.floorMod(System.nanoTime() / (FRAME_MS * 1_000_000L), animation.size());
                return animation.get(index);
            };
            Supplier<String> site = () -> "&" + plugin.theme().current().accentSoft() + "oculusai.space";
            registerServer.invoke(manager, TITLE, FRAME_MS, title);
            registerServer.invoke(manager, SITE, 500, site);
            managerType.getMethod("registerPlayerPlaceholder", String.class, int.class, Function.class)
                    .invoke(manager, LOGO, 500, logo);
            return () -> {
                if (!tab.isEnabled()) return;
                try {
                    for (String key : List.of(LOGO, TITLE, SITE)) {
                        unregister.invoke(manager, key);
                    }
                } catch (ReflectiveOperationException error) {
                    plugin.getLogger().log(Level.FINE, "Could not unregister the OculusAI TAB styling", error);
                }
            };
        } catch (ReflectiveOperationException | LinkageError error) {
            plugin.getLogger().log(Level.WARNING, "Could not register the OculusAI styling with TAB", error);
            return () -> {};
        }
    }

    private static List<String> frames(Theme theme) {
        int primary = Integer.parseInt(theme.primary().substring(1), 16);
        int secondary = Integer.parseInt(theme.secondary().substring(1), 16);
        int highlight = Integer.parseInt(theme.accentSoft().substring(1), 16);
        List<String> animation = new ArrayList<>();
        for (int position = -3; position < NAME.length() + 3; position++) {
            StringBuilder title = new StringBuilder();
            for (int letter = 0; letter < NAME.length(); letter++) {
                int base = blend(primary, secondary, (double) letter / (NAME.length() - 1));
                double weight = Math.max(0, 1 - Math.abs(position - letter) / 3.0);
                int color = blend(base, highlight, weight);
                title.append("&#").append(Integer.toHexString(0x1000000 | color).substring(1))
                        .append("&l").append(NAME.charAt(letter));
            }
            animation.add(title.toString());
        }
        return animation;
    }

    private static int blend(int left, int right, double ratio) {
        int result = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int start = (left >> shift) & 0xff;
            int end = (right >> shift) & 0xff;
            result |= (int) Math.round(start + (end - start) * ratio) << shift;
        }
        return result;
    }
}
