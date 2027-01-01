package me.everyone.oculusai.ui.menu;

import me.everyone.oculusai.ui.menu.checks.ProtectionMenu;
import me.everyone.oculusai.ui.menu.checks.PunishmentMenu;
import me.everyone.oculusai.ui.menu.monitor.MonitoringMenu;
import me.everyone.oculusai.ui.menu.tools.SettingsMenu;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.check.Alerts.VerboseScope;
import me.everyone.oculusai.ui.menu.checks.ChecksMenu;
import me.everyone.oculusai.ui.menu.checks.MitigationMenu;
import me.everyone.oculusai.ui.menu.monitor.PlayersMenu;
import me.everyone.oculusai.ui.menu.monitor.SuspiciousMenu;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class DashboardMenu extends Menu {

    private static final int SLOT_PROTECTION = 11;
    private static final int SLOT_PUNISHMENT = 13;
    private static final int SLOT_MONITORING = 12;
    private static final int SLOT_VERBOSE = 14;
    private static final int SLOT_INTERFACE = 15;
    private static final int SLOT_SUSPICIOUS = 21;
    private static final int SLOT_TROLL = 23;

    @Override protected boolean customLayout() { return true; }

    public DashboardMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return panelTitle(plugin.lang().text("dashboard.title"));
    }

    @Override
    protected Section section() {
        return Section.HOME;
    }

    @Override
    protected void build() {
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        boolean analysis = plugin.config().analysisEnabled();
        button(31, item(Material.COMPASS, plugin.lang().text("shared.refresh"), null), this::refresh);
        button(32, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                () -> afterClick(viewer::closeInventory));

        toggle(SLOT_MONITORING, item(Material.PLAYER_HEAD,
                        heading(strip(plugin.lang().text("dashboard.players.name"))),
                        List.of(plugin.lang().text("dashboard.players.online",
                                Map.of("value", Integer.toString(plugin.data().size()))))),
                () -> afterClick(() -> new PlayersMenu(plugin, viewer, this::open).open()),
                () -> afterClick(() -> new MonitoringMenu(plugin, viewer).open()));

        List<Check> checks = plugin.checks().all();
        long enabledChecks = checks.stream()
                .filter(c -> plugin.getConfig().getBoolean(c.enabledPath(), true))
                .count();
        ItemStack protectionIcon = item(Material.SHIELD,
                heading(ru ? "Проверки" : "Checks"),
                List.of(ru ? "§7ЛКМ §fПроверки §8· §7ПКМ §fЗащита" : "§7Left §fChecks §8· §7Right §fProtection",
                        plugin.lang().text("category.protection.checks-active",
                        Map.of(
                                "enabled", Long.toString(enabledChecks),
                                "total", Integer.toString(checks.size())))));
        if (analysis && enabledChecks > 0) {
            glow(protectionIcon);
        }
        toggle(SLOT_PROTECTION, protectionIcon,
                () -> afterClick(() -> new ChecksMenu(plugin, viewer, this::open).open()),
                () -> afterClick(() -> new ProtectionMenu(plugin, viewer).open()));

        boolean punishing = plugin.config().punishmentEnabled();
        ItemStack punishmentIcon = item(Material.IRON_SWORD,
                heading(strip(plugin.lang().text("dashboard.punish.name"))),
                List.of(plugin.lang().text(punishing
                        ? "dashboard.punish.state-on" : "dashboard.punish.state-off")));
        if (punishing) {
            glow(punishmentIcon);
        }
        button(SLOT_PUNISHMENT, punishmentIcon,
                () -> afterClick(() -> new PunishmentMenu(plugin, viewer, this::open).open()));

        boolean verbose = plugin.alerts().verboseEnabled(viewer.getUniqueId());
        button(SLOT_VERBOSE, item(verbose ? Material.LIME_DYE : Material.GRAY_DYE,
                        heading("Verbose"), List.of(plugin.lang().text(verbose
                                ? "dashboard.verbose-enabled" : "dashboard.verbose-disabled"))),
                this::toggleVerbose);
        var theme = plugin.theme().current();
        button(SLOT_INTERFACE, item(Material.NETHER_STAR,
                        heading(strip(plugin.lang().text("category.interface.title"))),
                        List.of(plugin.lang().text("dashboard.theme.current",
                                Map.of("value", plugin.lang().text("theme." + theme.id()))))),
                () -> afterClick(() -> new SettingsMenu(plugin, viewer).open()));

        int suspiciousCount = SuspiciousMenu.count(plugin);
        ItemStack suspiciousIcon = item(Material.BELL,
                heading(ru ? "Подозрительные сессии" : "Suspicious sessions"),
                List.of("§7" + (ru ? "Найдено" : "Flagged") + " §8» "
                        + (suspiciousCount > 0 ? "§c" : "§f") + suspiciousCount));
        if (suspiciousCount > 0) {
            glow(suspiciousIcon);
        }
        button(SLOT_SUSPICIOUS, suspiciousIcon,
                () -> afterClick(() -> new SuspiciousMenu(plugin, viewer, this::open).open()));

        boolean mitOn = plugin.config().mitigationEnabled();
        ItemStack trollIcon = item(mitOn ? Material.EGG : Material.GRAY_DYE,
                heading(ru ? "Троллинг" : "Troll Menu"),
                List.of(
                        "§7/ai troll",
                        "§7Aim §8» §f" + me.everyone.oculusai.check.Mitigation.displayMode(plugin.mitigation().aimMode()),
                        "§7Crystal §8» §f" + me.everyone.oculusai.check.Mitigation.displayMode(plugin.mitigation().crystalMode())));
        if (mitOn) {
            glow(trollIcon);
        }
        button(SLOT_TROLL, trollIcon,
                () -> afterClick(() -> new MitigationMenu(plugin, viewer, this::open).open()));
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
}
