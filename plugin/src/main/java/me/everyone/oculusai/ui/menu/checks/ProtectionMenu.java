package me.everyone.oculusai.ui.menu.checks;

import me.everyone.oculusai.ui.menu.DashboardMenu;
import me.everyone.oculusai.ui.menu.Menu;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.check.Checks;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class ProtectionMenu extends Menu {

    private static final int SLOT_MOVEMENT = 22;
    private static final int SLOT_CHECKS = 11;
    private static final int SLOT_PUNISHMENT = 13;
    private static final int SLOT_MITIGATION = 15;
    private static final int SLOT_TEST_MODE = 17;
    private static final int SLOT_BACK = 27;

    public ProtectionMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return panelTitle(plugin.lang().text("category.protection.title"));
    }

    @Override
    protected Section section() {
        return Section.PROTECTION;
    }

    @Override
    protected void build() {
        List<Check> checks = plugin.checks().all();
        long enabledChecks = checks.stream()
                .filter(c -> c.enabled(plugin.getConfig()))
                .count();
        boolean analysisOn = plugin.config().analysisEnabled();

        ItemStack checksIcon = item(analysisOn ? Material.SHIELD : Material.GRAY_DYE,
                heading(ChatColor.stripColor(plugin.lang().text("dashboard.checks.name"))),
                List.of(plugin.lang().text("category.protection.checks-active",
                        Map.of(
                                "enabled", Long.toString(enabledChecks),
                                "total", Integer.toString(checks.size())))));
        if (analysisOn && enabledChecks > 0) {
            glow(checksIcon);
        }
        button(SLOT_CHECKS, checksIcon, () -> new ChecksMenu(plugin, viewer).open());

        boolean punishing = plugin.config().punishmentEnabled();
        ItemStack punishIcon = item(punishing ? Material.NETHERITE_SWORD : Material.WOODEN_SWORD,
                heading(ChatColor.stripColor(plugin.lang().text("dashboard.punish.name"))),
                List.of(plugin.lang().text(punishing
                        ? "dashboard.punish.state-on" : "dashboard.punish.state-off")));
        if (punishing) {
            glow(punishIcon);
        }
        button(SLOT_PUNISHMENT, punishIcon, () -> new PunishmentMenu(plugin, viewer).open());

        boolean mitOn = plugin.config().mitigationEnabled();
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        ItemStack mitIcon = item(mitOn ? Material.EGG : Material.GRAY_DYE,
                heading(ru ? "Подавление / Троллинг" : "Mitigation / Trolling"),
                List.of(
                        "§7Aim §8» §f" + me.everyone.oculusai.check.Mitigation.displayMode(plugin.mitigation().aimMode()),
                        "§7Crystal §8» §f" + me.everyone.oculusai.check.Mitigation.displayMode(plugin.mitigation().crystalMode())));
        if (mitOn) {
            glow(mitIcon);
        }
        button(SLOT_MITIGATION, mitIcon, () -> new MitigationMenu(plugin, viewer, this::open).open());

        if (plugin.checks().movementSupported()) {
            boolean moving = Checks.moving(plugin.getConfig(), plugin.checks().movement());
            ItemStack movementIcon = item(moving ? Material.FEATHER : Material.GRAY_DYE,
                    heading(ChatColor.stripColor(plugin.lang().text("settings.movement.name"))),
                    List.of(plugin.lang().text(moving
                                    ? "settings.movement.enabled" : "settings.movement.disabled"),
                            plugin.lang().text("settings.movement.hint"),
                            plugin.lang().text("settings.movement.beta")));
            if (moving) {
                glow(movementIcon);
            }
            button(SLOT_MOVEMENT, movementIcon, () -> {
                Checks.move(plugin.getConfig(), plugin.checks().movement(), !moving);
                plugin.saveConfig();
                plugin.reloadEverything();
                refresh();
            });
        }

        boolean testMode = plugin.config().checkTestMode();
        ItemStack testIcon = item(testMode ? Material.REDSTONE_TORCH : Material.LEVER,
                heading(ChatColor.stripColor(plugin.lang().text("settings.test.name"))),
                List.of(plugin.lang().text(testMode
                        ? "settings.test.enabled" : "settings.test.disabled")));
        if (testMode) {
            glow(testIcon);
        }
        toggleButton(SLOT_TEST_MODE, testIcon, "checks.test-mode", true);

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> new DashboardMenu(plugin, viewer).open());
    }
}
