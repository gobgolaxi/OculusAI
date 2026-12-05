package me.everyone.oculusai.ui.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.core.Msg;
import me.everyone.oculusai.ui.gui.Menu;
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
    protected void build() {
        boolean analysis = plugin.config().analysisEnabled();
        boolean up = plugin.api().reachable();
        String modelName = plugin.api().activeModelName();

        List<String> powerLore = new ArrayList<>();
        powerLore.add(plugin.lang().text(analysis
                ? "dashboard.power.state-on" : "dashboard.power.state-off"));
        powerLore.add(plugin.lang().text(up
                ? "dashboard.service.up" : "dashboard.service.down"));
        if (modelName != null && !modelName.isBlank()) {
            powerLore.add(plugin.lang().text("category.power.model",
                    Map.of("value", modelName)));
        }
        powerLore.add(Msg.parse("<dark_gray>" + plugin.config().apiUrl()));
        powerLore.add("");
        powerLore.add(plugin.lang().text("dashboard.power.left"));

        ItemStack power = item(analysis ? Material.LEVER : Material.STONE_BUTTON,
                plugin.lang().text("dashboard.power.name"), powerLore);
        button(SLOT_POWER, power, () -> toggle("analysis.enabled", true));
        if (analysis) {
            pulse(SLOT_POWER);
        }

        button(SLOT_MONITORING, item(Material.ENDER_EYE,
                        plugin.lang().text("category.monitoring.name"),
                        List.of(
                                plugin.lang().text("category.monitoring.desc"),
                                "",
                                plugin.lang().text("dashboard.players.online",
                                        Map.of("value", Integer.toString(plugin.data().size()))),
                                plugin.lang().text("category.monitoring.journal-count",
                                        Map.of("value", Integer.toString(plugin.journal().entries().size()))),
                                "",
                                plugin.lang().text("category.click-open"))),
                () -> new MonitoringMenu(plugin, viewer).open());

        List<Check> checks = plugin.checks().all();
        long enabledChecks = checks.stream()
                .filter(c -> plugin.getConfig().getBoolean(c.enabledPath(), true))
                .count();
        boolean punishing = plugin.config().punishmentEnabled();

        button(SLOT_PROTECTION, item(Material.SHIELD,
                        plugin.lang().text("category.protection.name"),
                        List.of(
                                plugin.lang().text("category.protection.desc"),
                                "",
                                plugin.lang().text("category.protection.checks-active",
                                        Map.of(
                                                "enabled", Long.toString(enabledChecks),
                                                "total", Integer.toString(checks.size()))),
                                plugin.lang().text(punishing
                                        ? "dashboard.punish.state-on" : "dashboard.punish.state-off"),
                                "",
                                plugin.lang().text("category.click-open"))),
                () -> new ProtectionMenu(plugin, viewer).open());

        var theme = plugin.theme().current();
        button(SLOT_INTERFACE, item(Material.NETHER_STAR,
                        plugin.lang().text("category.interface.name"),
                        List.of(
                                plugin.lang().text("category.interface.desc"),
                                "",
                                plugin.lang().text("dashboard.theme.current",
                                        Map.of("value", plugin.lang().text("theme." + theme.id()))),
                                plugin.lang().text("dashboard.alertsound.current",
                                        Map.of("value", plugin.config().alertSoundName())),
                                "",
                                plugin.lang().text("category.click-open"))),
                () -> new SettingsMenu(plugin, viewer).open());

        button(SLOT_TOOLS, item(Material.ARMOR_STAND,
                        plugin.lang().text("category.tools.name"),
                        List.of(
                                plugin.lang().text("category.tools.desc"),
                                "",
                                plugin.lang().text("dashboard.dummy.count",
                                        Map.of("value", Integer.toString(plugin.npcs().count()))),
                                "",
                                plugin.lang().text("category.click-open"))),
                () -> new ToolsMenu(plugin, viewer).open());

        button(SLOT_REFRESH, item(Material.CLOCK, plugin.lang().text("shared.refresh"), null),
                this::refresh);
        button(SLOT_CLOSE, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                () -> viewer.closeInventory());
    }

    private void toggle(String path, boolean fallback) {
        plugin.getConfig().set(path, !plugin.getConfig().getBoolean(path, fallback));
        plugin.saveConfig();
        plugin.reloadEverything();
        refresh();
    }
}
