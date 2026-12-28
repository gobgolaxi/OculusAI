package me.everyone.oculusai.ui.menu.monitor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.storage.HistoryStore;
import me.everyone.oculusai.ui.menu.Menu;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class SuspiciousMenu extends Menu {

    private static final double MIN_PROBABILITY = 0.75D;
    private static final double MIN_LIVE_BUFFER = 2.0D;
    private static final double MIN_PEAK_BUFFER = 3.0D;

    private enum Filter {
        ALL, ONLINE, ALERTED;

        Filter next() {
            Filter[] values = values();
            return values[(ordinal() + 1) % values.length];
        }
    }

    private record Entry(
            UUID id,
            String name,
            boolean online,
            double currentBuffer,
            double peakBuffer,
            double currentProb,
            double peakProb,
            int alerts,
            int punishments,
            int windows,
            long lastAlertAt,
            long lastSeenAt,
            String lastEvent) {

        double riskBuffer() {
            return Math.max(currentBuffer, peakBuffer);
        }

        long activityAt() {
            return Math.max(lastAlertAt, lastSeenAt);
        }
    }

    private final Runnable back;
    private int page;
    private Filter filter = Filter.ALL;

    public SuspiciousMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, () -> new MonitoringMenu(plugin, viewer).open());
    }

    public SuspiciousMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    public static int count(OculusAI plugin) {
        return collect(plugin, Filter.ALL).size();
    }

    @Override
    protected boolean customLayout() {
        return true;
    }

    @Override
    protected Section section() {
        return Section.MONITOR;
    }

    @Override
    protected String title() {
        return panelTitle(text("Подозрительные", "Suspicious"));
    }

    private String text(String ru, String en) {
        return "ru".equalsIgnoreCase(plugin.config().language()) ? ru : en;
    }

    @Override
    protected void build() {
        List<Entry> entries = collect(plugin, filter);
        int capacity = size() - 9;
        int last = Math.max(0, entries.size() - 1) / capacity;
        page = Math.min(page, last);

        if (entries.isEmpty()) {
            set(13, item(Material.LIME_DYE,
                    "§a" + text("Подозрительных сессий нет", "No suspicious sessions"),
                    List.of("§7" + text("Активных флагов по фильтру не найдено.",
                            "No flagged sessions match the current filter."))));
        } else {
            int start = page * capacity;
            for (int i = start; i < Math.min(start + capacity, entries.size()); i++) {
                Entry entry = entries.get(i);
                ItemStack icon = entryIcon(entry);
                button(i - start, icon, click -> handleEntryClick(entry, click));
            }
        }

        footer(page, last, back, next -> page = next);
        button(size() - 1, filterIcon(entries.size()), () -> {
            filter = filter.next();
            page = 0;
            refresh();
        });
    }

    private ItemStack entryIcon(Entry entry) {
        String dot = entry.online()
                ? (entry.alerts() > 0 || entry.currentBuffer() >= MIN_LIVE_BUFFER ? "§c● " : "§a● ")
                : "§7○ ";
        String display = dot + (entry.alerts() > 0 ? plugin.theme().accent(entry.name()) : "§f" + entry.name());
        List<String> lore = buildLore(entry);
        Player online = entry.online() ? Bukkit.getPlayer(entry.id()) : null;
        if (online != null) {
            return head(online, display, lore);
        }
        return head(Bukkit.getOfflinePlayer(entry.id()), display, lore);
    }

    private List<String> buildLore(Entry entry) {
        List<String> lore = new ArrayList<>();
        if (entry.online()) {
            lore.add("§a" + text("Онлайн", "Online") + " §8· §7"
                    + text("Буфер", "Buffer") + " §f" + Msg.round(entry.currentBuffer(), 1));
        } else {
            lore.add("§7" + text("Оффлайн", "Offline") + (entry.lastSeenAt() > 0L
                    ? " §8· §7" + ago(entry.lastSeenAt()) : ""));
        }
        lore.add("§7" + text("Пик буфера", "Peak buffer") + " §8» §f" + Msg.round(entry.peakBuffer(), 1));
        lore.add("§7" + text("Пик Aim", "Peak Aim") + " §8» " + probColor(entry.peakProb())
                + Msg.probability(entry.peakProb()));
        lore.add("§7" + text("Алертов", "Alerts") + " §8» "
                + (entry.alerts() > 0 ? "§c" : "§f") + entry.alerts()
                + (entry.punishments() > 0
                        ? " §8· §4" + text("Наказаний", "Punishments") + " " + entry.punishments()
                        : ""));
        if (entry.lastAlertAt() > 0L) {
            lore.add("§7" + text("Последний алерт", "Last alert") + " §8» §f" + ago(entry.lastAlertAt()));
        }
        if (entry.lastEvent() != null && !entry.lastEvent().isBlank()) {
            String detail = entry.lastEvent().length() > 36
                    ? entry.lastEvent().substring(0, 35) + "…" : entry.lastEvent();
            lore.add("§8" + detail);
        }
        lore.add("");
        lore.add(plugin.theme().accent(text("ЛКМ", "LMB")) + " §7"
                + text("— история сессии", "— open session history"));
        if (entry.online()) {
            lore.add(plugin.theme().accent(text("ПКМ", "RMB")) + " §7"
                    + text("— телепорт к игроку", "— teleport to player"));
        }
        if (viewer.isOp() || viewer.hasPermission("oculusai.admin")) {
            lore.add("§c" + text("Shift+ПКМ", "Shift+RMB") + " §7"
                    + text("— убрать из списка", "— clear entry"));
        }
        return lore;
    }

    private void handleEntryClick(Entry entry, Click click) {
        if (click.shift() && click.right()) {
            if (!viewer.isOp() && !viewer.hasPermission("oculusai.admin")) {
                viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("shared.no-permission"));
                return;
            }
            plugin.history().forget(entry.id());
            viewer.sendMessage(plugin.config().prefix() + Msg.parse(text(
                    "<gray>Запись <white>" + entry.name() + " <gray>очищена.",
                    "<gray>Cleared session record for <white>" + entry.name() + "<gray>.")));
            refresh();
            return;
        }
        if (click.right() && entry.online()) {
            Player target = Bukkit.getPlayer(entry.id());
            if (target != null && target.isOnline()) {
                afterClick(() -> {
                    viewer.closeInventory();
                    viewer.teleport(target.getLocation());
                    viewer.sendMessage(plugin.config().prefix() + Msg.parse(text(
                            "<gray>Телепорт к <white>" + target.getName() + "<gray>.",
                            "<gray>Teleported to <white>" + target.getName() + "<gray>.")));
                });
            } else {
                refresh();
            }
            return;
        }
        afterClick(() -> new HistoryMenu(plugin, viewer, entry.id(), entry.name(), 0, this::open).open());
    }

    private ItemStack filterIcon(int shownCount) {
        String modeName = switch (filter) {
            case ALL -> text("Все", "All");
            case ONLINE -> text("Только онлайн", "Online only");
            case ALERTED -> text("Только с алертами", "Alerted only");
        };
        return item(Material.HOPPER,
                heading(text("Фильтр", "Filter")) + " §8· §f" + modeName,
                List.of(
                        "§7" + text("Найдено", "Shown") + " §8» §f" + shownCount,
                        "",
                        plugin.theme().accent(text("Нажми", "Click")) + " §7"
                                + text("для переключения", "to cycle filter")));
    }

    private static List<Entry> collect(OculusAI plugin, Filter filter) {
        Map<UUID, String> candidates = new LinkedHashMap<>();
        for (PlayerData data : plugin.data().all()) {
            candidates.put(data.uuid(), data.name());
        }
        for (UUID id : plugin.history().tracked()) {
            candidates.putIfAbsent(id, plugin.history().nameOf(id));
        }

        List<Entry> result = new ArrayList<>();
        for (Map.Entry<UUID, String> item : candidates.entrySet()) {
            UUID id = item.getKey();
            PlayerData live = plugin.data().get(id);
            boolean online = live != null && live.player() != null && live.player().isOnline();
            if (filter == Filter.ONLINE && !online) {
                continue;
            }

            HistoryStore.Tally tally = plugin.history().tally(id);
            double currentBuffer = online ? live.buffer() : 0.0D;
            double currentProb = online && Double.isFinite(live.probability()) ? live.probability() : 0.0D;
            double peakBuffer = Math.max(currentBuffer, plugin.history().peakBuffer(id));
            double peakProb = Math.max(currentProb, tally.peakProbability());
            int alerts = tally.alerts();
            int punishments = tally.punishments();

            if (filter == Filter.ALERTED && alerts <= 0 && punishments <= 0) {
                continue;
            }
            boolean suspicious = alerts > 0
                    || punishments > 0
                    || peakProb >= MIN_PROBABILITY
                    || currentBuffer >= MIN_LIVE_BUFFER
                    || peakBuffer >= MIN_PEAK_BUFFER;
            if (!suspicious) {
                continue;
            }

            String name = item.getValue();
            if (name == null || name.isBlank()) {
                name = id.toString().substring(0, 8);
            }
            int windows = Math.max(
                    online ? live.windowsAnalysed() : 0,
                    plugin.history().windowsAnalysed(id));
            long lastAlertAt = plugin.history().lastAlertAt(id);
            long lastSeenAt = online ? System.currentTimeMillis() : plugin.history().lastSeenAt(id);
            List<HistoryStore.Event> events = plugin.history().events(id);
            String lastEvent = events.isEmpty() ? "" : events.get(events.size() - 1).detail();

            result.add(new Entry(
                    id, name, online, currentBuffer, peakBuffer, currentProb, peakProb,
                    alerts, punishments, windows, lastAlertAt, lastSeenAt, lastEvent));
        }

        result.sort(Comparator
                .comparingInt((Entry e) -> (e.alerts() > 0 || e.punishments() > 0) ? 1 : 0).reversed()
                .thenComparing(Comparator.comparingDouble(Entry::riskBuffer).reversed())
                .thenComparing(Comparator.comparingDouble(Entry::peakProb).reversed())
                .thenComparing(Comparator.comparingLong(Entry::activityAt).reversed()));
        return result;
    }

    private static String probColor(double value) {
        if (value >= 0.90D) {
            return "§c";
        }
        if (value >= 0.75D) {
            return "§6";
        }
        if (value >= 0.50D) {
            return "§e";
        }
        return "§a";
    }

    private String ago(long timestamp) {
        long seconds = Math.max(0L, (System.currentTimeMillis() - timestamp) / 1000L);
        if (seconds < 60L) {
            return plugin.lang().text("history.time.seconds", Map.of("value", Long.toString(seconds)));
        }
        long minutes = seconds / 60L;
        if (minutes < 60L) {
            return plugin.lang().text("history.time.minutes", Map.of("value", Long.toString(minutes)));
        }
        long hours = minutes / 60L;
        if (hours < 24L) {
            return plugin.lang().text("history.time.hours", Map.of("value", Long.toString(hours)));
        }
        return plugin.lang().text("history.time.days", Map.of("value", Long.toString(hours / 24L)));
    }
}
