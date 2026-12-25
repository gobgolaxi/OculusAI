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
import me.everyone.oculusai.check.Alerts.VerboseScope;
import me.everyone.oculusai.ui.menu.checks.ChecksMenu;
import me.everyone.oculusai.ui.menu.monitor.PlayersMenu;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class DashboardMenu extends Menu {

    private static final int SLOT_PROTECTION = 10;
    private static final int SLOT_MONITORING = 12;
    private static final int SLOT_VERBOSE = 14;
    private static final int SLOT_RELOAD = 16;
    private static final int SLOT_POWER = 20;
    private static final int SLOT_INTERFACE = 22;
    private static final int SLOT_TOOLS = 24;
    private static final int SLOT_REFRESH = 38;
    private static final int SLOT_CLOSE = 40;

    public DashboardMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("dashboard.title"));
    }

    @Override
    protected int size() {
        return 45;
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

        powerLore.add("");
        powerLore.add(plugin.lang().text("dashboard.power.left"));
        powerLore.add(plugin.lang().text("dashboard.power.right"));
        ItemStack power = item(analysis ? Material.BEACON : Material.GRAY_DYE,
                heading("OculusAI"), powerLore);
        if (analysis) {
            glow(power);
        }
        toggle(SLOT_POWER, power, () -> toggle("analysis.enabled", true),
                () -> afterClick(() -> new SettingsMenu(plugin, viewer).open()));

        toggle(SLOT_MONITORING, item(Material.PLAYER_HEAD,
                        heading(strip(plugin.lang().text("dashboard.players.name"))),
                        List.of(plugin.lang().text("dashboard.players.online",
                                Map.of("value", Integer.toString(plugin.data().size()))),
                                "", plugin.lang().text("dashboard.players-click"),
                                plugin.lang().text("dashboard.monitor-click"))),
                () -> afterClick(() -> new PlayersMenu(plugin, viewer, this::open).open()),
                () -> afterClick(() -> new MonitoringMenu(plugin, viewer).open()));

        List<Check> checks = plugin.checks().all();
        long enabledChecks = checks.stream()
                .filter(c -> plugin.getConfig().getBoolean(c.enabledPath(), true))
                .count();
        ItemStack protectionIcon = item(Material.SHIELD,
                heading(strip(plugin.lang().text("dashboard.checks.name"))),
                List.of(plugin.lang().text("category.protection.checks-active",
                        Map.of(
                                "enabled", Long.toString(enabledChecks),
                                "total", Integer.toString(checks.size()))),
                        "", plugin.lang().text("dashboard.checks-click"),
                        plugin.lang().text("dashboard.protection-click")));
        if (analysis && enabledChecks > 0) {
            glow(protectionIcon);
        }
        toggle(SLOT_PROTECTION, protectionIcon,
                () -> afterClick(() -> new ChecksMenu(plugin, viewer, this::open).open()),
                () -> afterClick(() -> new ProtectionMenu(plugin, viewer).open()));

        boolean verbose = plugin.alerts().verboseEnabled(viewer.getUniqueId());
        button(SLOT_VERBOSE, item(verbose ? Material.LIME_DYE : Material.GRAY_DYE,
                        heading("Verbose"), List.of(plugin.lang().text(verbose
                                ? "dashboard.verbose-on" : "dashboard.verbose-off"),
                                plugin.lang().text("shared.click-toggle"))),
                this::toggleVerbose);
        button(SLOT_RELOAD, item(Material.REDSTONE,
                        heading(strip(plugin.lang().text("category.tools.reload.name"))),
                        List.of(plugin.lang().text("dashboard.reload-hint"))),
                click -> {
                    if (click.shift() && !click.right()) {
                        afterClick(() -> {
                            viewer.performCommand("oculusai:oculusai reload");
                            refresh();
                        });
                    }
                });

        var theme = plugin.theme().current();
        button(SLOT_INTERFACE, item(Material.NETHER_STAR,
                        heading(strip(plugin.lang().text("category.interface.title"))),
                        List.of(plugin.lang().text("dashboard.theme.current",
                                Map.of("value", plugin.lang().text("theme." + theme.id()))))),
                () -> afterClick(() -> new SettingsMenu(plugin, viewer).open()));

        button(SLOT_TOOLS, item(Material.ANVIL,
                        heading(strip(plugin.lang().text("category.tools.title"))),
                        List.of(plugin.lang().text("dashboard.dummy.count",
                                Map.of("value", Integer.toString(plugin.npcs().count()))))),
                () -> afterClick(() -> new ToolsMenu(plugin, viewer).open()));

        button(SLOT_REFRESH, item(Material.CLOCK, plugin.lang().text("shared.refresh"), null),
                this::refresh);
        button(SLOT_CLOSE, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                () -> afterClick(viewer::closeInventory));
    }

    private void toggleVerbose() {
        if (!viewer.hasPermission("oculusai.alerts") && !viewer.hasPermission("oculusai.admin")) {
            viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("shared.no-permission"));
            return;
        }
        if (plugin.alerts().verboseEnabled(viewer.getUniqueId())) {
            plugin.alerts().stopVerbose(viewer.getUniqueId());
        } else {
            plugin.alerts().toggleVerbose(viewer.getUniqueId(), VerboseScope.ALL, null);
        }
        refresh();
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
