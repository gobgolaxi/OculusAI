package me.everyone.oculusai.ui.menu;

import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.ui.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;

public final class ProtectionMenu extends Menu {

    private static final int SLOT_CHECKS = 11;
    private static final int SLOT_PUNISHMENT = 13;
    private static final int SLOT_TEST_MODE = 15;
    private static final int SLOT_BACK = 22;

    public ProtectionMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("category.protection.title"));
    }

    @Override
    protected int size() {
        return 27;
    }

    @Override
    protected void build() {
        List<Check> checks = plugin.checks().all();
        long enabledChecks = checks.stream()
                .filter(c -> plugin.getConfig().getBoolean(c.enabledPath(), true))
                .count();
        boolean analysisOn = plugin.config().analysisEnabled();

        button(SLOT_CHECKS, item(analysisOn ? Material.SHIELD : Material.GRAY_DYE,
                        plugin.lang().text("dashboard.checks.name"),
                        List.of(
                                plugin.lang().text(analysisOn
                                        ? "dashboard.checks.state-on" : "dashboard.checks.state-off"),
                                plugin.lang().text("category.protection.checks-active",
                                        Map.of(
                                                "enabled", Long.toString(enabledChecks),
                                                "total", Integer.toString(checks.size()))),
                                "",
                                plugin.lang().text("category.click-open"))),
                () -> new ChecksMenu(plugin, viewer).open());

        String animation = plugin.config().punishmentAnimation();
        boolean punishing = plugin.config().punishmentEnabled();
        button(SLOT_PUNISHMENT, item(punishing ? Material.IRON_SWORD : Material.WOODEN_SWORD,
                        plugin.lang().text("dashboard.punish.name"),
                        List.of(
                                plugin.lang().text(punishing
                                        ? "dashboard.punish.state-on" : "dashboard.punish.state-off"),
                                plugin.lang().text("dashboard.kickanim.current",
                                        Map.of("value", plugin.lang().textOr(
                                                "kickanim." + animation, animation))),
                                "",
                                plugin.lang().text("category.click-open"))),
                () -> new PunishmentMenu(plugin, viewer).open());

        boolean testMode = plugin.config().checkTestMode();
        toggleButton(SLOT_TEST_MODE, item(Material.LEVER,
                        plugin.lang().text("settings.test.name"),
                        List.of(
                                plugin.lang().text(testMode
                                        ? "settings.test.enabled" : "settings.test.disabled"),
                                "",
                                plugin.lang().text("settings.test.hint"),
                                plugin.lang().text("shared.click-toggle"))),
                "checks.test-mode", true);

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> new DashboardMenu(plugin, viewer).open());
    }
}
