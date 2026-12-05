package me.everyone.oculusai.ui.menu;

import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.ui.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class SettingsMenu extends Menu {

    private static final int SLOT_ALERT_SOUND = 11;
    private static final int SLOT_THEME = 13;
    private static final int SLOT_ANALYSIS = 15;
    private static final int SLOT_BACK = 22;

    private static final String[] ALERT_SOUNDS = {
            "BLOCK_NOTE_BLOCK_BELL",
            "ENTITY_EXPERIENCE_ORB_PICKUP",
            "BLOCK_ANVIL_PLACE",
            "UI_BUTTON_CLICK"
    };

    public SettingsMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("category.interface.title"));
    }

    @Override
    protected int size() {
        return 27;
    }

    @Override
    protected void build() {
        button(SLOT_ALERT_SOUND, item(Material.BELL,
                        plugin.lang().text("dashboard.alertsound.name"),
                        List.of(
                                plugin.lang().text("dashboard.alertsound.current",
                                        Map.of("value", plugin.config().alertSoundName())),
                                "",
                                plugin.lang().text("dashboard.alertsound.line1"),
                                plugin.lang().text("dashboard.alertsound.line2"),
                                "",
                                plugin.lang().text("shared.click-toggle"))),
                this::cycleAlertSound);

        var theme = plugin.theme().current();
        button(SLOT_THEME, item(Material.NETHER_STAR,
                        plugin.lang().text("dashboard.theme.name"),
                        List.of(
                                plugin.lang().text("dashboard.theme.current",
                                        Map.of("value", plugin.lang().text("theme." + theme.id()))),
                                "",
                                plugin.lang().text("shared.click-toggle"))),
                () -> {
                    var next = plugin.theme().cycle();
                    viewer.sendMessage(plugin.config().prefix()
                            + plugin.lang().text("dashboard.theme.changed",
                            Map.of("value", plugin.lang().text("theme." + next.id()))));
                    refresh();
                });

        toggleButton(SLOT_ANALYSIS, toggleItem(Material.COMPARATOR, "analysis",
                        plugin.config().analysisEnabled()),
                "analysis.enabled", true);

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> new DashboardMenu(plugin, viewer).open());
    }

    private void cycleAlertSound() {
        String current = plugin.config().alertSoundName();
        int index = 0;
        for (int i = 0; i < ALERT_SOUNDS.length; i++) {
            if (ALERT_SOUNDS[i].equalsIgnoreCase(current)) {
                index = (i + 1) % ALERT_SOUNDS.length;
                break;
            }
        }
        plugin.getConfig().set("buffer.alert-sound", ALERT_SOUNDS[index]);
        plugin.saveConfig();
        plugin.reloadEverything();
        refresh();
        viewer.playSound(viewer.getLocation(), plugin.config().alertSound(),
                plugin.config().alertSoundVolume(), plugin.config().alertSoundPitch());
    }

    private ItemStack toggleItem(Material material, String key, boolean value) {
        return item(material, plugin.lang().text("settings." + key + ".name"),
                List.of(
                        plugin.lang().text("settings." + key + (value ? ".enabled" : ".disabled")),
                        "",
                        plugin.lang().text("settings." + key + ".hint"),
                        plugin.lang().text("shared.click-toggle")));
    }
}
