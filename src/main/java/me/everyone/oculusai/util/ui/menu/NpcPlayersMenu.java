package me.everyone.oculusai.util.ui.menu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.player.PlayerData;
import me.everyone.oculusai.util.ui.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

public final class NpcPlayersMenu extends Menu {

    private static final int SLOT_CLEAR_ALL = 45;
    private static final int SLOT_BACK = 49;

    private final List<PlayerData> shown = new ArrayList<>();

    public NpcPlayersMenu(OculusAI plugin, Player viewer) {
        super(plugin, viewer);
    }

    @Override
    protected String title() {
        return plugin.theme().title("NPC игрокам");
    }

    @Override
    protected int size() {
        return 54;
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
                .comparingInt((PlayerData d) -> -plugin.npcs().ownedCount(d.uuid()))
                .thenComparing(PlayerData::name, String.CASE_INSENSITIVE_ORDER));

        int[] grid = grid();
        int idx = 0;
        for (PlayerData data : players) {
            if (idx >= grid.length) {
                break;
            }
            shown.add(data);
            int owned = plugin.npcs().ownedCount(data.uuid());
            String label = Msg.parse((owned > 0 ? "<green>" : "<white>") + data.name());
            List<String> lore = List.of(
                    Msg.parse("<white>Активных NPC: <accent>" + owned),
                    "",
                    Msg.parse(owned > 0
                            ? "<gray>ЛКМ: <red>убрать NPC"
                            : "<gray>ЛКМ: <green>заспавнить NPC"),
                    Msg.parse("<gray>ПКМ: <yellow>+1 NPC")
            );
            ItemStack icon = head(data.player(), label, lore);
            if (owned > 0) {
                glow(icon);
            }
            set(grid[idx++], icon);
        }

        button(SLOT_CLEAR_ALL, item(Material.TNT,
                        Msg.parse("<red>Убрать всех NPC"),
                        List.of(Msg.parse("<gray>Всего активно: <white>" + plugin.npcs().count()))),
                () -> {
                    plugin.npcs().clearAll();
                    viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("npc.cleared"));
                    refresh();
                });

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> new ToolsMenu(plugin, viewer).open());
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        if (!(viewer.hasPermission("oculusai.npc") || viewer.hasPermission("oculusai.admin"))) {
            viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("shared.no-permission"));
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
        boolean right = event.getClick().isRightClick();
        int owned = plugin.npcs().ownedCount(target.getUniqueId());
        if (!right && owned > 0) {
            plugin.npcs().clearOwned(target.getUniqueId());
            viewer.sendMessage(plugin.config().prefix()
                    + Msg.parse("<white>NPC для <accent>" + target.getName() + "<white> убран."));
        } else {
            int spawned = plugin.npcs().spawn(target, 1, NpcOptions.DEFAULT);
            viewer.sendMessage(plugin.config().prefix() + (spawned > 0
                    ? Msg.parse("<white>Заспавнен NPC для <accent>" + target.getName() + "<white>.")
                    : plugin.lang().text("npc.full", Map.of())));
        }
        refresh();
    }
}
