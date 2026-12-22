package me.everyone.oculusai.ui.menu;

import me.everyone.oculusai.ui.menu.checks.ProtectionMenu;
import me.everyone.oculusai.ui.menu.monitor.MonitoringMenu;
import me.everyone.oculusai.ui.menu.tools.SettingsMenu;
import me.everyone.oculusai.ui.menu.tools.ToolsMenu;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class DashboardMenu extends Menu {

    private static final int SLOT_POWER = 4;

    private static final int SLOT_MONITORING = 10;
    private static final int SLOT_PROTECTION = 12;
    private static final int SLOT_INTERFACE = 14;
    private static final int SLOT_TOOLS = 16;

    private static final int SLOT_REFRESH = 21;
    private static final int SLOT_CLOSE = 23;

    public DashboardMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("dashboard.title"));
    }

    @Override
    protected int size() {
        return 27;
    }

    @Override
    protected boolean fillBackground() {
        return true;
    }

    @Override
    protected void build() {
        boolean analysis = plugin.config().analysisEnabled();
        String modelName = plugin.api().activeModelName();

        List<String> powerLore = new ArrayList<>();
        powerLore.add(plugin.lang().text(analysis
                ? "dashboard.power.state-on" : "dashboard.power.state-off"));
        if (modelName != null && !modelName.isBlank()) {
            powerLore.add(plugin.lang().text("category.power.model",
                    Map.of("value", modelName)));
        }

        ItemStack power = item(analysis ? Material.BEACON : Material.GRAY_DYE,
                heading("OculusAI"), powerLore);
        if (analysis) {
            glow(power);
            pulse(SLOT_POWER);
        }
        button(SLOT_POWER, power, () -> toggle("analysis.enabled", true));

        button(SLOT_MONITORING, item(Material.ENDER_EYE,
                        heading(strip(plugin.lang().text("category.monitoring.title"))),
                        List.of(plugin.lang().text("dashboard.players.online",
                                Map.of("value", Integer.toString(plugin.data().size()))))),
                () -> new MonitoringMenu(plugin, viewer).open());

        List<Check> checks = plugin.checks().all();
        long enabledChecks = checks.stream()
                .filter(c -> plugin.getConfig().getBoolean(c.enabledPath(), true))
                .count();
        ItemStack protectionIcon = item(Material.SHIELD,
                heading(strip(plugin.lang().text("category.protection.title"))),
                List.of(plugin.lang().text("category.protection.checks-active",
                        Map.of(
                                "enabled", Long.toString(enabledChecks),
                                "total", Integer.toString(checks.size())))));
        if (analysis && enabledChecks > 0) {
            glow(protectionIcon);
        }
        button(SLOT_PROTECTION, protectionIcon,
                () -> new ProtectionMenu(plugin, viewer).open());

        var theme = plugin.theme().current();
        button(SLOT_INTERFACE, item(Material.NETHER_STAR,
                        heading(strip(plugin.lang().text("category.interface.title"))),
                        List.of(plugin.lang().text("dashboard.theme.current",
                                Map.of("value", plugin.lang().text("theme." + theme.id()))))),
                () -> new SettingsMenu(plugin, viewer).open());

        button(SLOT_TOOLS, item(Material.ANVIL,
                        heading(strip(plugin.lang().text("category.tools.title"))),
                        List.of(plugin.lang().text("dashboard.dummy.count",
                                Map.of("value", Integer.toString(plugin.npcs().count()))))),
                () -> new ToolsMenu(plugin, viewer).open());

        button(SLOT_REFRESH, item(Material.CLOCK, plugin.lang().text("shared.refresh"), null),
                this::refresh);
        button(SLOT_CLOSE, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                () -> viewer.closeInventory());
    }

    private static String strip(String text) {
        return ChatColor.stripColor(text);
    }

    private void toggle(String path, boolean fallback) {
        plugin.getConfig().set(path, !plugin.getConfig().getBoolean(path, fallback));
        plugin.saveConfig();
        plugin.reloadEverything();
        refresh();
    }
}
