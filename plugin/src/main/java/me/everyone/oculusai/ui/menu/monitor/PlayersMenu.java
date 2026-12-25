package me.everyone.oculusai.ui.menu.monitor;


import me.everyone.oculusai.ui.menu.Menu;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.core.text.Msg;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

public final class PlayersMenu extends Menu {

    private static final int SLOT_BACK = 49;

    private final List<PlayerData> shown = new ArrayList<>();

    private final Runnable back;
    private int page;

    public PlayersMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, () -> new MonitoringMenu(plugin, viewer).open());
    }

    public PlayersMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("players.title"));
    }

    @Override
    protected int size() {
        return 54;
    }

    @Override
    protected void build() {
        shown.clear();
        List<PlayerData> sorted = new ArrayList<>(plugin.data().all());
        sorted.sort(Comparator.comparingDouble(PlayerData::buffer).reversed());

        int[] grid = grid();
        int lastPage = Math.max(0, sorted.size() - 1) / grid.length;
        page = Math.min(page, lastPage);
        if (page > 0) {
            button(47, item(Material.ARROW, heading("« " + page + "/" + (lastPage + 1)), null), () -> {
                page--;
                refresh();
            });
        }
        if (page < lastPage) {
            button(51, item(Material.ARROW, heading((page + 2) + "/" + (lastPage + 1) + " »"), null), () -> {
                page++;
                refresh();
            });
        }
        int start = page * grid.length;
        int slot = 0;
        for (PlayerData data : sorted.subList(start, Math.min(start + grid.length, sorted.size()))) {
            shown.add(data);
            set(grid[slot++], head(data.player(), name(data), lore(data)));
        }

        set(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null));
    }

    private String name(PlayerData data) {
        double fraction = data.buffer() / plugin.config().bufferMax();
        return Msg.parse("<" + Msg.heatColour(fraction) + ">" + data.name());
    }

    private List<String> lore(PlayerData data) {
        double fraction = data.buffer() / plugin.config().bufferMax();
        List<String> lore = new ArrayList<>();
        lore.add(plugin.lang().text("players.buffer", Map.of(
                "value", Msg.round(data.buffer(), 1),
                "max", Msg.round(plugin.config().bufferMax(), 0))));
        lore.add(Msg.parse(Msg.bar(fraction, 12)));
        lore.add(plugin.lang().text("players.last-reading", Map.of("value",
                Msg.probability(data.displayProbability(!plugin.detection().mathEnabled())))));
        lore.add(plugin.lang().text("players.windows", Map.of("value", Integer.toString(data.windowsAnalysed()))));
        if (data.recording()) {
            lore.add(plugin.lang().text("players.recording", Map.of("value", Integer.toString(data.recordedCount()))));
        }
        if (data.windowsAnalysed() == 0) {
            lore.add("");
            lore.add(plugin.lang().text("players.only-fighting"));
        }
        int npcCount = plugin.npcs().ownedCount(data.uuid());
        lore.add(Msg.parse("<white>NPC: <accent>" + npcCount));
        lore.add("");
        lore.add(plugin.lang().text("players.click"));
        lore.add(Msg.parse("<gray>ПКМ: <white>" + (npcCount > 0 ? "убрать NPC" : "заспавнить NPC")));
        return lore;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        int slot = event.getSlot();
        if (slot == SLOT_BACK) {
            afterClick(back);
            return;
        }
        int index = gridIndex(slot);
        if (index >= 0 && index < shown.size()) {
            PlayerData target = shown.get(index);
            if (event.getClick().isRightClick()) {
                if (!(viewer.hasPermission("oculusai.npc") || viewer.hasPermission("oculusai.admin"))) {
                    viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("shared.no-permission"));
                    return;
                }
                Player targetPlayer = target.player();
                if (targetPlayer == null || !targetPlayer.isOnline()) {
                    refresh();
                    return;
                }
                if (plugin.npcs().ownedCount(target.uuid()) > 0) {
                    plugin.npcs().clearOwned(target.uuid());
                    viewer.sendMessage(plugin.config().prefix()
                            + Msg.parse("<white>NPC для <accent>" + target.name() + "<white> убран."));
                } else {
                    int spawned = plugin.npcs().spawn(targetPlayer, 1, NpcOptions.DEFAULT);
                    viewer.sendMessage(plugin.config().prefix() + (spawned > 0
                            ? Msg.parse("<white>Заспавнен NPC для <accent>" + target.name() + "<white>.")
                            : plugin.lang().text("npc.full")));
                }
                refresh();
                return;
            }
            plugin.displays().watch(viewer, target);
            viewer.closeInventory();
            viewer.sendMessage(plugin.config().prefix()
                    + plugin.lang().text("players.watching", Map.of("player", target.name())));
        }
    }
}
