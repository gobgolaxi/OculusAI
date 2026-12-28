package me.everyone.oculusai.ui.menu.checks;

import me.everyone.oculusai.ui.menu.Menu;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.punishment.Animations;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class PunishmentMenu extends Menu {

    private static final int SLOT_HEADER = 4;

    private static final int[] ANIMATION_SLOTS = {10, 11, 12, 13, 14, 15, 16, 21, 22, 23};

    private static final int SLOT_ENABLED = 19;
    private static final int SLOT_STRIP = 20;
    private static final int SLOT_BANWAVE = 24;
    private static final int SLOT_BAN_AFTER = 25;
    private static final int SLOT_BAN_WITH = 26;
    private static final int SLOT_BACK = 27;

    private final Runnable back;

    public PunishmentMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, () -> new ProtectionMenu(plugin, viewer).open());
    }

    public PunishmentMenu(OculusAI plugin, Player viewer, Runnable back) {
        super(plugin, viewer);
        this.back = back;
    }

    @Override
    protected String title() {
        return panelTitle(plugin.lang().text("punish-menu.title"));
    }

    @Override
    protected Section section() {
        return Section.PROTECTION;
    }

    @Override
    protected void build() {
        boolean enabled = plugin.config().punishmentEnabled();
        boolean strip = plugin.config().punishmentStrip();
        String current = plugin.config().punishmentAnimation();
        int banAfter = plugin.config().punishmentBanAfter();

        set(SLOT_HEADER, item(Material.IRON_SWORD, plugin.lang().text("punish-menu.header"),
                List.of(
                        plugin.lang().text(enabled
                                ? "punish-menu.state-on" : "punish-menu.state-off"),
                        plugin.lang().text("punish-menu.command",
                                Map.of("value", command())))));

        for (int i = 0; i < Animations.ALL.size() && i < ANIMATION_SLOTS.length; i++) {
            String id = Animations.ALL.get(i);
            boolean chosen = id.equals(current);
            List<String> lore = new ArrayList<>();
            lore.add(plugin.lang().text(chosen
                    ? "punish-menu.animation-chosen" : "punish-menu.animation-pick"));
            if (Animations.isRandomPool(id)) {
                lore.add("");
                lore.add(plugin.lang().textOr("punish-menu." + id + "-note",
                        plugin.lang().text("punish-menu.random-note")));
            }
            if (id.equals(Animations.ASCEND) && !strip) {
                lore.add("");
                lore.add(plugin.lang().text("punish-menu.ascend-needs-strip"));
            }
            ItemStack icon = item(icon(id),
                    heading(org.bukkit.ChatColor.stripColor(plugin.lang().textOr("kickanim." + id, id))), lore);
            if (chosen) {
                glow(icon);
            }
            int slot = ANIMATION_SLOTS[i];
            button(slot, icon, () -> choose(id));
        }

        button(SLOT_ENABLED, item(enabled ? Material.REDSTONE_TORCH : Material.LEVER,
                plugin.lang().text("punish-menu.enabled.name"),
                List.of(
                        plugin.lang().text(enabled
                                ? "punish-menu.state-on" : "punish-menu.state-off"))),
                () -> flip("punishment.enabled", enabled));

        button(SLOT_STRIP, item(strip ? Material.HOPPER : Material.CHEST,
                plugin.lang().text("punish-menu.strip.name"),
                List.of(
                        plugin.lang().text(strip
                                ? "punish-menu.state-on" : "punish-menu.state-off"),
                        plugin.lang().text("punish-menu.strip.line1"))),
                () -> flip("punishment.strip", strip));

        boolean bwEnabled = plugin.punishments().isBanwaveEnabled();
        int bwQueued = plugin.punishments().banwaveQueue().size();
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        ItemStack bwIcon = item(Material.CLOCK,
                heading("Banwave"),
                List.of(
                        "§7" + (ru ? "Режим" : "Mode") + " §8» "
                                + (bwEnabled ? "§a" + (ru ? "Вкл" : "On") : "§7" + (ru ? "Выкл" : "Off")),
                        "§7" + (ru ? "В очереди" : "Queued") + " §8» "
                                + (bwQueued > 0 ? "§c" : "§f") + bwQueued));
        if (bwEnabled || bwQueued > 0) {
            glow(bwIcon);
        }
        button(SLOT_BANWAVE, bwIcon,
                () -> afterClick(() -> new BanwaveMenu(plugin, viewer, this::open).open()));

        button(SLOT_BAN_AFTER, item(banAfter > 0 ? Material.BARRIER : Material.PAPER,
                plugin.lang().text("punish-menu.ban.name"),
                List.of(
                        banAfter > 0
                                ? plugin.lang().text("punish-menu.ban.after",
                                        Map.of("value", Integer.toString(banAfter)))
                                : plugin.lang().text("punish-menu.ban.none"),
                        "",
                        plugin.lang().text("punish-menu.ban.left"),
                        plugin.lang().text("punish-menu.ban.right"),
                        plugin.lang().text("punish-menu.ban.shift"))),
                click -> {
                    int step = click.shift() ? 5 : 1;
                    int next = Math.max(0, Math.min(100,
                            banAfter + (click.right() ? -step : step)));
                    plugin.getConfig().set("punishment.ban-after", next);
                    save();
                });

        set(SLOT_BAN_WITH, item(Material.WRITABLE_BOOK,
                plugin.lang().text("punish-menu.ban.command-name"),
                List.of(plugin.lang().text("punish-menu.ban.with",
                        Map.of("value", banCommand())))));

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> afterClick(back));
    }

    private void choose(String id) {
        plugin.getConfig().set("punishment.animation", id);
        save();
    }

    private void flip(String path, boolean current) {
        plugin.getConfig().set(path, !current);
        save();
    }

    private void save() {
        plugin.saveConfig();
        plugin.reloadEverything();
        refresh();
    }

    private String command() {
        String command = plugin.config().punishmentCommand();
        return command == null || command.isBlank()
                ? plugin.lang().text("punish-menu.command-none")
                : shorten(command);
    }

    private String banCommand() {
        String command = plugin.config().punishmentBanCommand();
        return command == null || command.isBlank()
                ? plugin.lang().text("punish-menu.ban.vanilla")
                : shorten(command);
    }

    private static String shorten(String command) {
        return command.length() <= 28 ? command : command.substring(0, 25) + "...";
    }

    private static Material icon(String id) {
        return switch (id) {
            case Animations.ASCEND -> Material.FEATHER;
            case Animations.VORTEX -> Material.ENDER_EYE;
            case Animations.LIGHTNING -> Material.BLAZE_ROD;
            case Animations.WARDEN -> {
                Material sculk = Material.matchMaterial("SCULK_SHRIEKER");
                yield sculk != null ? sculk : Material.SOUL_LANTERN;
            }
            case Animations.TCK_BUS -> Material.MINECART;
            case Animations.FPV_DRONE -> Material.TNT;
            case Animations.RANDOM -> Material.ENDER_PEARL;
            case Animations.RANDOM_CLASSIC -> Material.NETHER_STAR;
            case Animations.RANDOM_RU -> Material.FIRE_CHARGE;
            default -> Material.BARRIER;
        };
    }
}
