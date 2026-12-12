package me.everyone.oculusai.util.ui.menu;

import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.ui.gui.Menu;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class MonitoringMenu extends Menu {

    private static final int SLOT_PLAYERS = 10;
    private static final int SLOT_JOURNAL = 12;
    private static final int SLOT_ALWAYS_PROB = 14;
    private static final int SLOT_PROB_HEIGHT = 16;
    private static final int SLOT_BACK = 22;

    public MonitoringMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("category.monitoring.title"));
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
        button(SLOT_PLAYERS, item(Material.PLAYER_HEAD,
                        heading(ChatColor.stripColor(plugin.lang().text("dashboard.players.name"))),
                        List.of(plugin.lang().text("dashboard.players.online",
                                Map.of("value", Integer.toString(plugin.data().size()))))),
                () -> new PlayersMenu(plugin, viewer).open());

        button(SLOT_JOURNAL, item(Material.WRITABLE_BOOK,
                        heading(ChatColor.stripColor(plugin.lang().text("dashboard.journal.name"))),
                        List.of(plugin.lang().text("category.monitoring.journal-count",
                                Map.of("value", Integer.toString(plugin.journal().entries().size()))))),
                () -> new JournalMenu(plugin, viewer).open());

        boolean allowed = (viewer.hasPermission("oculusai.admin") || viewer.hasPermission("oculusai.alwaysprob"));
        boolean alwaysProb = plugin.displays().isAlwaysProb(viewer.getUniqueId());
        ItemStack alwaysProbIcon = item(allowed ? Material.ENDER_EYE : Material.BARRIER,
                heading(ChatColor.stripColor(plugin.lang().text("dashboard.alwaysprob.name"))),
                List.of(allowed
                        ? plugin.lang().text(alwaysProb
                                ? "dashboard.alwaysprob.state-on" : "dashboard.alwaysprob.state-off")
                        : plugin.lang().text("shared.no-permission")));
        if (allowed && alwaysProb) {
            glow(alwaysProbIcon);
        }
        button(SLOT_ALWAYS_PROB, alwaysProbIcon, this::toggleAlwaysProb);

        double hologramHeight = plugin.hudConfig().hologramHeight();
        button(SLOT_PROB_HEIGHT, item(Material.END_ROD,
                        heading(ChatColor.stripColor(plugin.lang().text("dashboard.probheight.name"))),
                        List.of(
                                plugin.lang().text("dashboard.probheight.value",
                                        Map.of("value", Msg.round(hologramHeight, 2))),
                                Msg.parse("<gray>ЛКМ +0.1 / ПКМ -0.1"))),
                click -> {
                    double step = click.shift() ? 0.5D : 0.1D;
                    if (!plugin.hudConfig().adjustHologramHeight(click.right() ? -step : step)) {
                        viewer.sendMessage(plugin.config().prefix()
                                + plugin.lang().text("dashboard.probheight.save-failed"));
                    }
                    refresh();
                });

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> new DashboardMenu(plugin, viewer).open());
    }

    private void toggleAlwaysProb() {
        if (!(viewer.hasPermission("oculusai.admin") || viewer.hasPermission("oculusai.alwaysprob"))) {
            viewer.sendMessage(plugin.config().prefix()
                    + plugin.lang().text("shared.no-permission"));
            return;
        }
        if (!plugin.displays().supportsAlwaysProb()) {
            viewer.sendMessage(plugin.config().prefix()
                    + plugin.lang().text("dashboard.alwaysprob.unsupported"));
            return;
        }
        if (plugin.displays().isAlwaysProb(viewer.getUniqueId())) {
            plugin.displays().disableAlwaysProb(viewer);
            viewer.sendMessage(plugin.config().prefix()
                    + plugin.lang().text("dashboard.alwaysprob.turned-off"));
        } else if (plugin.displays().enableAlwaysProb(viewer)) {
            viewer.sendMessage(plugin.config().prefix()
                    + plugin.lang().text("dashboard.alwaysprob.turned-on"));
        }
        refresh();
    }
}
