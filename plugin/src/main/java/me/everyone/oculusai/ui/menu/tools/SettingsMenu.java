package me.everyone.oculusai.ui.menu.tools;

import me.everyone.oculusai.ui.menu.DashboardMenu;
import me.everyone.oculusai.ui.menu.Menu;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class SettingsMenu extends Menu {

    private static final int SLOT_ALERT_SOUND = 10;
    private static final int SLOT_THEME = 12;
    private static final int SLOT_PROB_FORMAT = 14;
    private static final int SLOT_ANALYSIS = 16;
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
    protected boolean fillBackground() {
        return true;
    }

    @Override
    protected void build() {
        button(SLOT_ALERT_SOUND, item(Material.BELL,
                        heading(ChatColor.stripColor(plugin.lang().text("dashboard.alertsound.name"))),
                        List.of(plugin.lang().text("dashboard.alertsound.current",
                                Map.of("value", plugin.config().alertSoundName())))),
                this::cycleAlertSound);

        var theme = plugin.theme().current();
        ItemStack themeIcon = item(Material.NETHER_STAR,
                heading(ChatColor.stripColor(plugin.lang().text("dashboard.theme.name"))),
                List.of(plugin.lang().text("dashboard.theme.current",
                        Map.of("value", plugin.lang().text("theme." + theme.id())))));
        glow(themeIcon);
        button(SLOT_THEME, themeIcon, () -> {
            var next = plugin.theme().cycle();
            viewer.sendMessage(plugin.config().prefix()
                    + plugin.lang().text("dashboard.theme.changed",
                    Map.of("value", plugin.lang().text("theme." + next.id()))));
            refresh();
        });

        boolean percent = plugin.config().probabilityPercent();
        ItemStack probFormatIcon = item(Material.NAME_TAG,
                heading(ChatColor.stripColor(plugin.lang().textOr("settings.prob-format.name", "Формат вероятности"))),
                List.of(plugin.lang().textOr(percent
                        ? "settings.prob-format.percent" : "settings.prob-format.float",
                        percent ? "<gray>Текущий: <white>100.0%" : "<gray>Текущий: <white>1.000")));
        if (percent) {
            glow(probFormatIcon);
        }
        toggleButton(SLOT_PROB_FORMAT, probFormatIcon, "display.probability-percent", false);

        boolean analysis = plugin.config().analysisEnabled();
        ItemStack analysisIcon = item(analysis ? Material.COMPARATOR : Material.GRAY_DYE,
                heading(ChatColor.stripColor(plugin.lang().text("settings.analysis.name"))),
                List.of(plugin.lang().text(analysis
                        ? "settings.analysis.enabled" : "settings.analysis.disabled")));
        if (analysis) {
            glow(analysisIcon);
        }
        toggleButton(SLOT_ANALYSIS, analysisIcon, "analysis.enabled", true);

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
}
