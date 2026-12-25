package me.everyone.oculusai.ui.menu.monitor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.ui.menu.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class PlayersMenu extends Menu {
    private final Runnable back;
    private int page;

    public PlayersMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, () -> new MonitoringMenu(plugin, viewer).open());
    }

    public PlayersMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override protected boolean showBorder() { return false; }
    @Override protected int size() { return 54; }
    @Override protected String title() {
        return panelTitle(plugin.lang().text("players.title"));
    }

    private String panelTitle(String label) {
        return "§0» §8§lOculusAI §8| §0" + org.bukkit.ChatColor.stripColor(label);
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
        int last = Math.max(0, players.size() - 1) / 45;
        page = Math.min(page, last);
        int start = page * 45;
        for (int i = start; i < Math.min(start + 45, players.size()); i++) {
            PlayerData data = players.get(i);
            ItemStack icon = head(data.player(), "§7┃ §8OculusAI §f" + data.name(), summary(data));
            button(i - start, icon, click -> select(data, click));
        }
        button(45, item(Material.BEACON, "§7┃ §8OculusAI §f" + text("Модели", "Models"),
                List.of(model("aim"), model("crystal"), "", plugin.lang().text("shared.refresh"))), this::refresh);
        if (page > 0) {
            button(48, item(Material.ARROW, "§b« " + page, null), () -> {
                page--;
                refresh();
            });
        }
        button(49, item(Material.COMPASS, plugin.lang().text("shared.refresh"), null), this::refresh);
        if (page < last) {
            button(50, item(Material.ARROW, "§b" + (page + 2) + " »", null), () -> {
                page++;
                refresh();
            });
        }
        button(53, item(Material.ARROW, plugin.lang().text("shared.back"), null), () -> afterClick(back));
    }

    private String model(String id) {
        var check = plugin.checks().find(id);
        boolean enabled = check != null && plugin.config().analysisEnabled()
                && plugin.getConfig().getBoolean(check.enabledPath(), true)
                && plugin.api().reachable() && (!id.equals("crystal") || plugin.api().crystalModel());
        String mode = text("выключено", "off");
        if (enabled) {
            mode = plugin.config().punishmentEnabled() && !(check.testOnly() && plugin.config().checkTestMode())
                    ? text("алерты и наказания", "alerts and punishments") : text("только алерты", "alerts only");
        }
        String modelName = id.equals("aim") ? plugin.api().activeModelName() : "";
        String suffix = modelName == null || modelName.isBlank() ? "" : " §a[" + modelName + "]";
        return "§8┃ " + (enabled ? "§a✔ " : "§c✘ ") + "§f" + id.toUpperCase(Locale.ROOT) + " §8» §7" + mode;
    }

    private static List<Double> aim(PlayerData data) {
        return data.readings().stream().map(PlayerData.Reading::probability).filter(Double::isFinite).toList();
    }

    private List<String> summary(PlayerData data) {
        List<String> lore = new ArrayList<>();
        lore.add("§8┃ §7" + text("Средняя и последние проверки", "Average and recent scores") + " §8(" + text("до 20", "up to 20") + ")");
        lore.add("");
        List<String> left = column("AIM", aim(data));
        List<String> right = column("CRYSTAL", data.crystal().recentScores());
        for (int i = 0; i < left.size(); i++) {
            lore.add(left.get(i) + "     " + right.get(i));
        }
        lore.add("§8§m                                                    ");
        lore.add(text("§b[ЛКМ] §fТелепорт   §b[ПКМ] §fВсе проверки", "§b[LMB] §fTeleport   §b[RMB] §fAll checks"));
        lore.add(text("§7Shift + ЛКМ » Следить    Shift + ПКМ » NPC", "§7Shift + LMB » Watch    Shift + RMB » NPC"));
        return lore;
    }

    private static List<String> column(String label, List<Double> scores) {
        List<Double> recent = scores.subList(Math.max(0, scores.size() - 20), scores.size());
        double average = recent.stream().mapToDouble(Double::doubleValue).average().orElse(Double.NaN);
        List<String> rows = new ArrayList<>();
        rows.add("§8┃ §f" + label + " §8» " + score(average) + (label.equals("AIM") ? "                   " : ""));
        for (int row = 0; row < 4; row++) {
            StringBuilder line = new StringBuilder("§8┃");
            for (int i = row * 5; i < row * 5 + 5; i++) {
                line.append(" ").append(i < recent.size() ? score(recent.get(i)) : "§8—   ");
            }
            rows.add(line.toString());
        }
        return rows;
    }

    private static int band(double value) {
        if (value >= 0.9) return 4;
        if (value >= 0.75) return 3;
        if (value >= 0.5) return 2;
        return value >= 0.25 ? 1 : 0;
    }

    private static String score(double value) {
        if (!Double.isFinite(value)) return "§8—   ";
        return "§" + "a2e6c".charAt(band(value)) + String.format(Locale.ROOT, "%.2f", value);
    }

    private void select(PlayerData data, Click click) {
        Player target = data.player();
        if (target == null || !target.isOnline() || plugin.data().get(data.uuid()) != data) {
            refresh();
            return;
        }
        if (!click.event().isLeftClick() && !click.right()) {
            return;
        }
        if (click.shift() && click.right()) {
            toggleNpc(target);
        } else if (click.shift()) {
            afterClick(() -> {
                plugin.displays().watch(viewer, data);
                viewer.closeInventory();
                viewer.sendMessage(plugin.config().prefix()
                        + plugin.lang().text("players.watching", Map.of("player", data.name())));
            });
        } else if (click.right()) {
            afterClick(() -> new Scores(plugin, viewer, data).open());
        } else if (allowed("oculusai.mod")) {
            afterClick(() -> {
                viewer.closeInventory();
                plugin.platform().onEntity(target, () -> {
                    var location = target.getLocation();
                    plugin.platform().onEntity(viewer, () -> plugin.platform().teleport(viewer, location, null));
                });
            });
        }
    }

    private boolean allowed(String permission) {
        if (viewer.isOp() || viewer.hasPermission(permission) || viewer.hasPermission("oculusai.admin")) return true;
        viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("shared.no-permission"));
        return false;
    }

    private void toggleNpc(Player target) {
        if (!allowed("oculusai.npc")) return;
        Runnable done = () -> plugin.platform().onEntity(viewer, () -> {
            if (viewer.getOpenInventory().getTopInventory() == getInventory()) refresh();
        });
        if (plugin.npcs().hasOwned(target.getUniqueId())) {
            plugin.npcs().clearOwned(target.getUniqueId(), done);
        } else {
            plugin.platform().onEntity(target, () -> {
                int count = plugin.npcs().spawn(target, 1, NpcOptions.DEFAULT);
                if (count == 0) plugin.platform().onEntity(viewer,
                        () -> viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("npc.full")));
                done.run();
            });
        }
    }

    private final class Scores extends Menu {
        private final PlayerData data;
        private int offsetPage;

        Scores(OculusAI plugin, Player viewer, PlayerData data) {
            super(plugin, viewer);
            this.data = data;
        }

        @Override protected boolean showBorder() { return false; }
        @Override protected int size() { return 54; }
        @Override protected String title() {
            return panelTitle(text("Проверки ", "Checks ") + data.name());
        }

        @Override
        protected void build() {
            List<Double> aimScores = aim(data);
            List<Double> crystal = data.crystal().recentScores();
            int last = Math.max(0, Math.max(aimScores.size(), crystal.size()) - 1) / 16;
            offsetPage = Math.min(offsetPage, last);
            ItemStack filler = item(Material.BLACK_STAINED_GLASS_PANE, " ", null);
            for (int slot = 0; slot < 54; slot++) set(slot, filler);
            group(0, "Aim", Material.DIAMOND_SWORD, aimScores);
            group(18, "Crystal", Material.END_CRYSTAL, crystal);
            if (offsetPage > 0) {
                button(47, item(Material.ARROW, "§b« " + offsetPage, null), () -> {
                    offsetPage--;
                    refresh();
                });
            }
            button(48, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                    () -> afterClick(PlayersMenu.this::open));
            button(49, item(Material.COMPASS, plugin.lang().text("shared.refresh"),
                    List.of("§7" + (offsetPage + 1) + " / " + (last + 1))), this::refresh);
            button(50, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                    () -> afterClick(viewer::closeInventory));
            if (offsetPage < last) {
                button(51, item(Material.ARROW, "§b" + (offsetPage + 2) + " »", null), () -> {
                    offsetPage++;
                    refresh();
                });
            }
        }

        private void group(int start, String name, Material icon, List<Double> values) {
            set(start, item(icon, "§f" + name, List.of("§7" + text("Оценок: ", "Scores: ") + values.size())));
            Material[] panes = {Material.LIME_STAINED_GLASS_PANE, Material.GREEN_STAINED_GLASS_PANE,
                    Material.YELLOW_STAINED_GLASS_PANE, Material.ORANGE_STAINED_GLASS_PANE,
                    Material.RED_STAINED_GLASS_PANE};
            for (int i = 0; i < 16; i++) {
                int index = values.size() - 1 - offsetPage * 16 - i;
                if (index < 0) break;
                double value = values.get(index);
                int slot = start + 1 + i + i / 8;
                set(slot, item(panes[band(value)], "§7┃ §f" + text("Проверка", "Check") + " §8#" + (index + 1),
                        List.of("§8┃ §7" + text("Шанс", "Score") + " §8» §" + "a2e6c".charAt(band(value))
                                + Math.round(value * 100) + "%", "§8┃ §7" + text("Вид", "Type") + " §8» §f" + name)));
            }
        }
    }
}
