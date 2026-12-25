package me.everyone.oculusai.ui.menu.tools;

import me.everyone.oculusai.ui.menu.DashboardMenu;
import me.everyone.oculusai.ui.menu.Menu;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.core.text.Msg;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;

public final class ToolsMenu extends Menu {

    private static final int SLOT_DUMMY = 10;
    private static final int SLOT_PLAYER_NPCS = 12;
    private static final int SLOT_DATASETS = 14;
    private static final int SLOT_RELOAD = 16;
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
    protected boolean fillBackground() {
        return true;
    }

    @Override
    protected void build() {
        boolean canNpc = viewer.hasPermission("oculusai.npc");
        button(SLOT_DUMMY, item(canNpc ? Material.ARMOR_STAND : Material.BARRIER,
                        heading(ChatColor.stripColor(plugin.lang().text("dashboard.dummy.name"))),
                        List.of(canNpc
                                ? plugin.lang().text("dashboard.dummy.count",
                                        Map.of("value", Integer.toString(plugin.npcs().count())))
                                : plugin.lang().text("shared.no-permission"))),
                () -> {
                    if (!viewer.hasPermission("oculusai.npc")) {
                        viewer.sendMessage(plugin.config().prefix()
                                + plugin.lang().text("shared.no-permission"));
                        return;
                    }
                    afterClick(viewer::closeInventory);
                    if (plugin.npcs().hasOwned(viewer.getUniqueId())) {
                        plugin.npcs().clearOwned(viewer.getUniqueId());
                        viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("npc.cleared"));
                        return;
                    }
                    int spawned = plugin.npcs().spawn(viewer, 1, NpcOptions.DEFAULT);
                    viewer.sendMessage(plugin.config().prefix() + plugin.lang().text(
                            spawned > 0 ? "npc.spawned"
                                    : plugin.npcs().supported() ? "npc.full" : "npc.unsupported",
                            Map.of("value", Integer.toString(spawned))));
                });

        button(SLOT_PLAYER_NPCS, item(canNpc || viewer.hasPermission("oculusai.admin") ? Material.PLAYER_HEAD : Material.BARRIER,
                        heading("NPC игрокам"),
                        List.of(
                                Msg.parse("<white>Заспавнить/убрать NPC"),
                                Msg.parse("<white>конкретному игроку онлайн"),
                                plugin.lang().text("dashboard.dummy.count",
                                        Map.of("value", Integer.toString(plugin.npcs().count()))))),
                () -> {
                    if (!(viewer.hasPermission("oculusai.npc") || viewer.hasPermission("oculusai.admin"))) {
                        viewer.sendMessage(plugin.config().prefix()
                                + plugin.lang().text("shared.no-permission"));
                        return;
                    }
                    afterClick(() -> new NpcPlayersMenu(plugin, viewer).open());
                });

        boolean canData = viewer.hasPermission("oculusai.data");
        button(SLOT_DATASETS, item(canData ? Material.CHEST : Material.BARRIER,
                        heading(ChatColor.stripColor(plugin.lang().text("dashboard.datasets.name"))),
                        canData ? null : List.of(plugin.lang().text("shared.no-permission"))),
                () -> {
                    if (!viewer.hasPermission("oculusai.data")) {
                        viewer.sendMessage(plugin.config().prefix()
                                + plugin.lang().text("shared.no-permission"));
                        return;
                    }
                    plugin.menus().openSessions(viewer);
                });

        button(SLOT_RELOAD, item(Material.REDSTONE,
                        heading(ChatColor.stripColor(plugin.lang().text("category.tools.reload.name"))),
                        null),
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
