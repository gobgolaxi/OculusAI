package me.everyone.oculusai.ui.menu;

import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.ui.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;

public final class ToolsMenu extends Menu {

    private static final int SLOT_DUMMY = 11;
    private static final int SLOT_DATASETS = 13;
    private static final int SLOT_RELOAD = 15;
    private static final int SLOT_BACK = 22;

    public ToolsMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("category.tools.title"));
    }

    @Override
    protected int size() {
        return 27;
    }

    @Override
    protected void build() {
        boolean canNpc = viewer.hasPermission("oculusai.npc");
        button(SLOT_DUMMY, item(canNpc ? Material.ARMOR_STAND : Material.BARRIER,
                        plugin.lang().text("dashboard.dummy.name"),
                        List.of(
                                plugin.lang().text("dashboard.dummy.count",
                                        Map.of("value", Integer.toString(plugin.npcs().count()))),
                                "",
                                canNpc
                                        ? plugin.lang().text("category.tools.dummy-hint")
                                        : plugin.lang().text("shared.no-permission"))),
                () -> {
                    if (!viewer.hasPermission("oculusai.npc")) {
                        viewer.sendMessage(plugin.config().prefix()
                                + plugin.lang().text("shared.no-permission"));
                        return;
                    }
                    viewer.closeInventory();
                    int spawned = plugin.npcs().spawn(viewer, 1, NpcOptions.DEFAULT);
                    viewer.sendMessage(plugin.config().prefix() + plugin.lang().text(
                            spawned > 0 ? "npc.spawned"
                                    : plugin.npcs().supported() ? "npc.full" : "npc.unsupported",
                            Map.of("value", Integer.toString(spawned))));
                });

        boolean canData = viewer.hasPermission("oculusai.data");
        button(SLOT_DATASETS, item(canData ? Material.CHEST : Material.BARRIER,
                        plugin.lang().text("dashboard.datasets.name"),
                        List.of(
                                plugin.lang().text("dashboard.datasets.line1"),
                                "",
                                canData
                                        ? plugin.lang().text("dashboard.datasets.click")
                                        : plugin.lang().text("shared.no-permission"))),
                () -> {
                    if (!viewer.hasPermission("oculusai.data")) {
                        viewer.sendMessage(plugin.config().prefix()
                                + plugin.lang().text("shared.no-permission"));
                        return;
                    }
                    plugin.menus().openSessions(viewer);
                });

        button(SLOT_RELOAD, item(Material.REDSTONE,
                        plugin.lang().text("category.tools.reload.name"),
                        List.of(
                                plugin.lang().text("category.tools.reload.hint"))),
                () -> {
                    plugin.reloadEverything();
                    viewer.sendMessage(plugin.config().prefix()
                            + plugin.lang().text("category.tools.reload.done"));
                    refresh();
                });

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> new DashboardMenu(plugin, viewer).open());
    }
}
