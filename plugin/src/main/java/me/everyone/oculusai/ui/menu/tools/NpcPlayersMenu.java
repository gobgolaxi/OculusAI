package me.everyone.oculusai.ui.menu.tools;

import me.everyone.oculusai.ui.menu.Menu;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

public final class NpcPlayersMenu extends Menu {

    private static final int SLOT_CLEAR_ALL = 35;
    private static final int SLOT_PREVIOUS = 29;
    private static final int SLOT_BACK = 27;
    private static final int SLOT_NEXT = 33;

    private final List<PlayerData> shown = new ArrayList<>();
    private int page;

    public NpcPlayersMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return panelTitle("NPC игрокам");
    }

    @Override
    protected Section section() {
        return Section.TOOLS;
    }

    @Override
    protected void build() {
        shown.clear();
        List<PlayerData> players = new ArrayList<>();
        for (PlayerData d : plugin.data().all()) {
            if (d.player() != null && d.player().isOnline()) {
                players.add(d);
            }
        }
        players.sort(Comparator
                .comparing(PlayerData::name, String.CASE_INSENSITIVE_ORDER));

        int[] grid = grid();
        int lastPage = Math.max(0, players.size() - 1) / grid.length;
        page = Math.min(page, lastPage);
        pageControl(page, lastPage + 1, this::refresh);
        int start = page * grid.length;
        int idx = 0;
        for (PlayerData data : players.subList(start, Math.min(start + grid.length, players.size()))) {
            shown.add(data);
            int owned = plugin.npcs().ownedCount(data.uuid());
            String label = Msg.parse((owned > 0 ? "<green>" : "<white>") + data.name());
            List<String> lore = List.of(
                    Msg.parse("<white>Активных NPC: <accent>" + owned),
                    "",
                    Msg.parse(owned > 0
                            ? "<gray>ЛКМ: <red>убрать NPC"
                            : "<gray>ЛКМ: <green>заспавнить NPC"),
                    Msg.parse("<gray>ПКМ: <yellow>+1 NPC"),
                    Msg.parse("<gray>Shift+Клик: <accent>настройки NPC")
            );
            ItemStack icon = head(data.player(), label, lore);
            if (owned > 0) {
                glow(icon);
            }
            set(grid[idx++], icon);
        }

        button(SLOT_CLEAR_ALL, item(Material.TNT,
                        Msg.parse("<red>Убрать всех NPC"),
                        List.of(Msg.parse("<gray>Всего активно: <white>" + plugin.npcs().sparringCount()))),
                () -> {
                    if (!canManageNpcs()) {
                        return;
                    }
                    plugin.npcs().clearSparringNpcs();
                    viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("npc.cleared"));
                    refresh();
                });

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> afterClick(() -> new ToolsMenu(plugin, viewer).open()));
        if (page > 0) {
            button(SLOT_PREVIOUS, item(Material.ARROW, plugin.lang().text("npc.previous"), null), () -> {
                page--;
                refresh();
            });
        }
        if (page < lastPage) {
            button(SLOT_NEXT, item(Material.ARROW, plugin.lang().text("npc.next"), null), () -> {
                page++;
                refresh();
            });
        }
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        ClickType click = event.getClick();
        if ((!click.isLeftClick() && !click.isRightClick()) || !canManageNpcs()) {
            return;
        }
        int index = gridIndex(event.getSlot());
        if (index < 0 || index >= shown.size()) {
            return;
        }
        PlayerData targetData = shown.get(index);
        Player target = targetData.player();
        if (target == null || !target.isOnline()) {
            refresh();
            return;
        }
        boolean shift = event.getClick().isShiftClick();
        boolean right = event.getClick().isRightClick();
        int owned = plugin.npcs().ownedCount(target.getUniqueId());
        if (shift) {
            UUID dummyId = plugin.npcs().firstOwned(target.getUniqueId());
            if (dummyId == null) {
                viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("npc.no-active"));
            } else {
                afterClick(() -> new DummyMenu(plugin, viewer, dummyId, this::open).open());
            }
            return;
        }
        if (!right && owned > 0) {
            plugin.npcs().clearOwned(target.getUniqueId(), () -> plugin.platform().onEntity(viewer, () -> {
                viewer.sendMessage(plugin.config().prefix()
                        + Msg.parse("<white>NPC для <accent>" + target.getName() + "<white> убран."));
                if (viewer.getOpenInventory().getTopInventory() == getInventory()) {
                    refresh();
                }
            }));
        } else {
            plugin.platform().onEntity(target, () -> {
                int spawned = plugin.npcs().spawn(target, 1, NpcOptions.DEFAULT);
                plugin.platform().onEntity(viewer, () -> {
                    viewer.sendMessage(plugin.config().prefix() + (spawned > 0
                            ? Msg.parse("<white>Заспавнен NPC для <accent>" + target.getName() + "<white>.")
                            : plugin.lang().text(plugin.npcs().supported() ? "npc.full" : "npc.unsupported", Map.of())));
                    if (viewer.getOpenInventory().getTopInventory() == getInventory()) {
                        refresh();
                    }
                });
            });
        }
    }

    private boolean canManageNpcs() {
        if (viewer.hasPermission("oculusai.npc") || viewer.hasPermission("oculusai.admin")) {
            return true;
        }
        viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("shared.no-permission"));
        return false;
    }
}
