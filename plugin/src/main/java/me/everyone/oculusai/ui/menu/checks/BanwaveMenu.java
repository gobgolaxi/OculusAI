package me.everyone.oculusai.ui.menu.checks;

import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.punishment.Punishments;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.ui.menu.Menu;
import me.everyone.oculusai.ui.menu.monitor.HistoryMenu;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class BanwaveMenu extends Menu {

    private static final int SLOT_TOGGLE = 29;
    private static final int SLOT_RUN = 33;
    private static final int SLOT_CLEAR = 35;

    private final Runnable back;
    private int page;

    public BanwaveMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, () -> new PunishmentMenu(plugin, viewer).open());
    }

    public BanwaveMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override
    protected boolean customLayout() {
        return true;
    }

    @Override
    protected Section section() {
        return Section.PROTECTION;
    }

    @Override
    protected String title() {
        return panelTitle("Banwave");
    }

    private String text(String ru, String en) {
        return "ru".equalsIgnoreCase(plugin.config().language()) ? ru : en;
    }

    @Override
    protected void build() {
        List<Punishments.BanwaveEntry> queue = plugin.punishments().banwaveQueue();
        int capacity = size() - 9;
        int last = Math.max(0, queue.size() - 1) / capacity;
        page = Math.min(page, last);

        if (queue.isEmpty()) {
            set(13, item(Material.LIME_DYE,
                    "§a" + text("Очередь Banwave пуста", "Banwave queue is empty"),
                    List.of("§7" + text("Читеры появятся здесь, когда включён режим Banwave.",
                            "Flagged players will queue here when Banwave mode is enabled."))));
        } else {
            int start = page * capacity;
            for (int i = start; i < Math.min(start + capacity, queue.size()); i++) {
                Punishments.BanwaveEntry entry = queue.get(i);
                Player online = Bukkit.getPlayer(entry.uuid());
                boolean isOnline = online != null && online.isOnline();
                String display = (isOnline ? "§c● " : "§7○ ") + plugin.theme().accent(entry.name());
                List<String> lore = new ArrayList<>();
                lore.add("§7" + text("Статус", "Status") + " §8» "
                        + (isOnline ? "§a" + text("Онлайн", "Online") : "§7" + text("Оффлайн", "Offline")));
                lore.add("§7Aim §8» §c" + Msg.probability(entry.probability()));
                lore.add("§7" + text("Буфер", "Buffer") + " §8» §f" + Msg.round(entry.buffer(), 1));
                lore.add("");
                lore.add(plugin.theme().accent(text("ЛКМ", "LMB")) + " §7"
                        + text("— история игрока", "— open history"));
                lore.add("§c" + text("Shift+ПКМ", "Shift+RMB") + " §7"
                        + text("— убрать из очереди", "— remove from queue"));

                ItemStack icon = isOnline
                        ? head(online, display, lore)
                        : head(Bukkit.getOfflinePlayer(entry.uuid()), display, lore);
                button(i - start, icon, click -> {
                    if (click.shift() && click.right()) {
                        plugin.punishments().removeFromBanwave(entry.uuid());
                        refresh();
                        return;
                    }
                    afterClick(() -> new HistoryMenu(plugin, viewer, entry.uuid(), entry.name(), 0, this::open).open());
                });
            }
        }

        footer(page, last, back, next -> page = next);

        boolean enabled = plugin.punishments().isBanwaveEnabled();
        int interval = plugin.punishments().banwaveIntervalMinutes();
        ItemStack toggleIcon = item(enabled ? Material.CLOCK : Material.LEVER,
                heading("Banwave") + " §8· " + (enabled ? "§a" + text("Вкл", "On") : "§7" + text("Выкл", "Off")),
                List.of(
                        "§7" + text("Авто-волна", "Auto-wave") + " §8» §f"
                                + (interval > 0 ? interval + " " + text("мин", "min") : text("вручную", "manual")),
                        "",
                        plugin.theme().accent(text("ЛКМ", "LMB")) + " §7" + text("— переключить", "— toggle")));
        if (enabled) {
            glow(toggleIcon);
        }
        button(SLOT_TOGGLE, toggleIcon, () -> {
            plugin.getConfig().set("punishment.banwave.enabled", !enabled);
            plugin.saveConfig();
            refresh();
        });

        ItemStack runIcon = item(queue.isEmpty() ? Material.GRAY_DYE : Material.TNT,
                (queue.isEmpty() ? "§7" : "§c") + text("Запустить волну", "Run Banwave"),
                List.of("§7" + text("В очереди", "Queued") + " §8» §f" + queue.size()));
        button(SLOT_RUN, runIcon, () -> {
            if (queue.isEmpty()) {
                return;
            }
            plugin.punishments().runBanwave(viewer.getName());
            refresh();
        });

        button(SLOT_CLEAR, item(Material.BUCKET,
                        "§e" + text("Очистить очередь", "Clear queue"),
                        List.of("§7" + text("Убрать всех без наказания", "Remove all without punishing"))),
                () -> {
                    plugin.punishments().clearBanwave();
                    refresh();
                });
    }
}
