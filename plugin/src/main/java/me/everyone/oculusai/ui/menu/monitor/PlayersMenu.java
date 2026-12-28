package me.everyone.oculusai.ui.menu.monitor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.storage.HistoryStore.Metric;
import me.everyone.oculusai.ui.menu.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class PlayersMenu extends Menu {
    private static final List<Material> PANES = List.of(Material.LIME_STAINED_GLASS_PANE,
            Material.GREEN_STAINED_GLASS_PANE, Material.YELLOW_STAINED_GLASS_PANE,
            Material.ORANGE_STAINED_GLASS_PANE, Material.RED_STAINED_GLASS_PANE);
    private final Runnable back;
    private int page;

    public PlayersMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, () -> new MonitoringMenu(plugin, viewer).open());
    }

    public PlayersMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override protected boolean customLayout() { return true; }
    @Override protected Section section() { return Section.MONITOR; }
    @Override protected String title() {
        return panelTitle(plugin.lang().text("players.title"));
    }

    private String text(String ru, String en) {
        return "ru".equalsIgnoreCase(plugin.config().language()) ? ru : en;
    }

    @Override
    protected void build() {
        List<PlayerData> players = new ArrayList<>(plugin.data().all());
        players.removeIf(data -> data.player() == null || !data.player().isOnline());
        players.sort(Comparator.comparingDouble(PlayerData::buffer).reversed()
                .thenComparing(PlayerData::name, String.CASE_INSENSITIVE_ORDER));
        int capacity = size() - 9;
        int last = Math.max(0, players.size() - 1) / capacity;
        page = Math.min(page, last);
        int start = page * capacity;
        for (int i = start; i < Math.min(start + capacity, players.size()); i++) {
            PlayerData data = players.get(i);
            ItemStack icon = head(data.player(), "§7┃ §f" + data.name(), summary(data));
            button(i - start, icon, () -> afterClick(() -> {
                if (plugin.data().get(data.uuid()) == data && data.player() != null && data.player().isOnline()) {
                    openProfile(data.uuid(), data.name());
                } else {
                    refresh();
                }
            }));
        }
        footer(page, last, back, next -> page = next);
    }

    private static String metric(String name) {
        return Msg.parse("<gradient:#ffffff:#9ca3af>" + name + "</gradient>");
    }

    private static List<Double> aim(PlayerData data) {
        return data.readings().stream().map(PlayerData.Reading::probability).filter(Double::isFinite).toList();
    }

    private List<String> summary(PlayerData data) {
        List<Double> scores = aim(data);
        List<Double> recent = scores.subList(Math.max(0, scores.size() - 20), scores.size());
        List<String> lore = new ArrayList<>();
        lore.add(metric("Aim") + " §8» §7" + text("Средняя", "Average") + " " + average(recent));
        for (int i = recent.size() - 1; i >= 0; i -= 4) {
            List<String> row = new ArrayList<>();
            for (int j = i; j >= 0 && j > i - 4; j--) {
                row.add(score(recent.get(j)));
            }
            lore.add(String.join("  ", row));
        }
        return lore;
    }

    private static String average(List<Double> scores) {
        return score(scores.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN));
    }

    private static int band(double value) {
        if (value >= 0.9) return 4;
        if (value >= 0.75) return 3;
        if (value >= 0.5) return 2;
        return value >= 0.25 ? 1 : 0;
    }

    private static String score(double value) {
        return Double.isFinite(value) ? "§" + "a2e6c".charAt(band(value)) + Msg.probability(value) : "§7—";
    }

    public void openProfile(UUID id, String name) {
        new Profile(plugin, viewer, id, name).open();
    }

    private final class Profile extends Menu {
        private final UUID id;
        private final String name;
        private int offsetPage;

        Profile(OculusAI plugin, Player viewer, UUID id, String name) {
            super(plugin, viewer);
            this.id = id;
            this.name = name;
        }

        @Override protected boolean customLayout() { return true; }
        @Override protected Section section() { return Section.MONITOR; }
        @Override protected String title() {
            return panelTitle(text("Профиль ", "Profile ") + name);
        }

        @Override
        protected void build() {
            PlayerData data = plugin.data().get(id);
            List<Double> aimScores = data != null ? aim(data) : plugin.history().readings(id).stream()
                    .map(PlayerData.Reading::probability).filter(Double::isFinite).toList();
            List<Double> hits = plugin.history().scores(id, Metric.HITS);
            List<Double> crystal = plugin.history().scores(id, Metric.CRYSTAL);
            int longest = Math.max(aimScores.size(), Math.max(hits.size(), crystal.size()));
            int last = Math.max(0, longest - 1) / 8;
            offsetPage = Math.min(offsetPage, last);
            group(0, "Aim", Material.BOW, aimScores);
            group(9, "Hits", Material.DIAMOND_SWORD, hits);
            group(18, "Crystal", Material.END_CRYSTAL, crystal);
            if (viewer.hasPermission("oculusai.journal")) {
                button(size() - 1, item(Material.BOOK, text("История", "History"), null),
                        () -> afterClick(() -> plugin.menus().openJournal(viewer, id, name)));
            }
            footer(offsetPage, last, PlayersMenu.this::open, next -> offsetPage = next);
        }

        private void group(int start, String name, Material icon, List<Double> values) {
            int end = Math.max(0, values.size() - offsetPage * 8);
            int from = Math.max(0, end - 8);
            String label = metric(name);
            set(start, item(icon, label, List.of("§7" + text("Средняя", "Average") + " §8» " + average(values.subList(from, end)))));
            for (int i = 0; i < 8; i++) {
                int index = end - 1 - i;
                if (index < 0) {
                    set(start + 1 + i, glass(Material.GRAY_STAINED_GLASS_PANE));
                    continue;
                }
                double value = values.get(index);
                set(start + 1 + i, item(PANES.get(band(value)), label + " §8» " + score(value),
                        List.of("§7" + text("Проверка", "Check") + " §f#" + (index + 1))));
            }
        }
    }
}
