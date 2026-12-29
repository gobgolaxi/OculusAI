package me.everyone.oculusai.ui.menu.checks;

import me.everyone.oculusai.ui.menu.Menu;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class PunishmentMenu extends Menu {

    private static final int SLOT_SUMMARY = 4;
    private static final int SLOT_ENABLED = 11;
    private static final int SLOT_BAN = 12;
    private static final int SLOT_ANIMATION = 13;
    private static final int SLOT_STRIP = 14;
    private static final int SLOT_BANWAVE = 15;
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
        boolean wave = plugin.punishments().isBanwaveEnabled();
        int queued = plugin.punishments().banwaveQueue().size();
        int banAfter = plugin.config().punishmentBanAfter();

        set(SLOT_SUMMARY, item(Material.BOOK, text("summary.name"), summary(enabled, wave, banAfter)));

        button(SLOT_ENABLED, lit(enabled, item(enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                heading(text("enabled.name")),
                List.of(text(enabled ? "state-on" : "state-off"), text(enabled ? "enabled.now-on" : "enabled.now-off"),
                        "", text("click-toggle")))),
                () -> flip("punishment.enabled", enabled));

        List<String> ban = new ArrayList<>();
        ban.add(banAfter > 0 ? text("ban.after", Integer.toString(banAfter)) : text("ban.never"));
        if (banAfter > 0 && !blank(plugin.config().punishmentBanCommand())) {
            ban.add(text("ban.command", shorten(plugin.config().punishmentBanCommand())));
        }
        ban.add("");
        ban.add(text("ban.more"));
        ban.add(text("ban.less"));
        button(SLOT_BAN, lit(banAfter > 0, item(Material.IRON_BARS, heading(text("ban.name")), ban)),
                click -> {
                    int step = click.shift() ? 5 : 1;
                    plugin.getConfig().set("punishment.ban-after",
                            Math.max(0, Math.min(100, banAfter + (click.right() ? -step : step))));
                    save();
                });

        String animation = plugin.config().punishmentAnimation();
        List<String> scene = new ArrayList<>();
        scene.add(text("animation.now",
                ChatColor.stripColor(plugin.lang().textOr("kickanim." + animation, animation))));
        unseen(scene, banAfter);
        scene.add("");
        scene.add(text("click-pick"));
        button(SLOT_ANIMATION, item(AnimationMenu.icon(animation), heading(text("animation.name")), scene),
                () -> afterClick(() -> new AnimationMenu(plugin, viewer, this::open).open()));

        List<String> drop = new ArrayList<>(List.of(text(strip ? "state-on" : "state-off"), text("strip.hint")));
        unseen(drop, banAfter);
        drop.add("");
        drop.add(text("click-toggle"));
        button(SLOT_STRIP, lit(strip, item(Material.CHEST, heading(text("strip.name")), drop)),
                () -> flip("punishment.strip", strip));

        button(SLOT_BANWAVE, lit(wave || queued > 0, item(Material.CLOCK, heading(text("wave.name")),
                List.of(text(wave ? "state-on" : "state-off"), text("wave.hint"),
                        text("wave.queued", Integer.toString(queued)), "", text("click-open")))),
                () -> afterClick(() -> new BanwaveMenu(plugin, viewer, this::open).open()));

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> afterClick(back));
    }

    /** What happens to a caught cheater with the settings as they are. */
    private List<String> summary(boolean enabled, boolean wave, int banAfter) {
        if (!enabled) {
            return List.of(text("summary.none"));
        }
        List<String> lines = new ArrayList<>();
        if (wave) {
            lines.add(text("summary.wave"));
        }
        String command = plugin.config().punishmentCommand();
        if (banAfter != 1) {
            lines.add(blank(command) ? text("summary.kick") : text("summary.command", shorten(command)));
        }
        if (banAfter > 0) {
            lines.add(banAfter == 1 ? text("summary.ban-now")
                    : text("summary.ban", Integer.toString(banAfter)));
        }
        return lines;
    }

    /** A command of the owner's own replaces the plugin's kick or ban together with its show. */
    private void unseen(List<String> lore, int banAfter) {
        boolean kicks = banAfter != 1 && blank(plugin.config().punishmentCommand());
        boolean bans = banAfter > 0 && blank(plugin.config().punishmentBanCommand());
        if (!kicks && !bans) {
            lore.add(text("unseen"));
        }
    }

    private String text(String key) {
        return plugin.lang().text("punish-simple." + key);
    }

    private String text(String key, String value) {
        return plugin.lang().text("punish-simple." + key, Map.of("value", value));
    }

    private static boolean blank(String command) {
        return command == null || command.isBlank();
    }

    private static ItemStack lit(boolean on, ItemStack icon) {
        return on ? glow(icon) : icon;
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

    private static String shorten(String command) {
        return command.length() <= 28 ? command : command.substring(0, 25) + "...";
    }
}
