package me.everyone.oculusai.ui.menu.tools;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.ui.menu.Menu;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class DummyMenu extends Menu {

    private static final int SLOT_MOVEMENT = 10;
    private static final int SLOT_ATTACKING = 12;
    private static final int SLOT_KNOCKBACK = 14;
    private static final int SLOT_INVULNERABLE = 16;
    private static final int SLOT_REMOVE = 32;
    private static final int SLOT_BACK = 27;

    private final UUID dummyId;
    private final Runnable back;

    public DummyMenu(OculusAI plugin, Player viewer, UUID dummyId) {
        this(plugin, viewer, dummyId, viewer::closeInventory);
    }

    DummyMenu(OculusAI plugin, Player viewer, UUID dummyId, Runnable back) {
        super(plugin, viewer);
        this.dummyId = dummyId;
        this.back = back;
    }

    @Override
    protected String title() {
        return panelTitle(plugin.lang().text("dummy.title"));
    }

    @Override
    protected Section section() {
        return Section.TOOLS;
    }

    @Override
    protected boolean requiresInteractPermission() {
        return false;
    }

    private String text(String ru, String en) {
        return "ru".equalsIgnoreCase(plugin.config().language()) ? ru : en;
    }

    @Override
    protected void build() {
        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> afterClick(back));

        NpcOptions options = plugin.testServer().optionsOf(dummyId);
        if (options == null) {
            viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("dummy.gone"));
            return;
        }

        // 1. Movement & Speed (LMB +0.1, RMB -0.1, Shift toggles stationary)
        ItemStack moveIcon = item(
                options.stationary() ? Material.IRON_BOOTS : Material.FEATHER,
                heading(text("Движение", "Movement")),
                List.of(
                        options.stationary()
                                ? "§7" + text("Режим", "Mode") + " §8» §e" + text("Стоит на месте", "Stationary")
                                : "§7" + text("Скорость", "Speed") + " §8» §f" + formatDecimal(options.speed()),
                        "",
                        plugin.theme().accent(text("ЛКМ / ПКМ", "LMB / RMB")) + " §7"
                                + text("— скорость ±0.1", "— speed ±0.1"),
                        plugin.theme().accent("Shift") + " §7"
                                + text("— стоять / двигаться", "— toggle stationary")));
        if (!options.stationary()) {
            glow(moveIcon);
        }
        button(SLOT_MOVEMENT, moveIcon, click -> {
            NpcOptions current = plugin.testServer().optionsOf(dummyId);
            if (current == null) {
                afterClick(back);
                return;
            }
            if (click.shift()) {
                plugin.testServer().updateOptions(dummyId, current.withStationary(!current.stationary()));
            } else {
                double delta = click.right() ? -0.1D : 0.1D;
                double nextSpeed = NpcOptions.clampSpeed(Math.max(NpcOptions.MIN_SPEED, current.speed() + delta));
                plugin.testServer().updateOptions(dummyId, current.withStationary(false).withSpeed(nextSpeed));
            }
            refresh();
        });

        // 2. Attacking toggle
        ItemStack attackIcon = item(
                options.attacking() ? Material.IRON_SWORD : Material.WOODEN_SWORD,
                heading(ChatColor.stripColor(plugin.lang().text("dummy.attacking.name"))),
                List.of(
                        plugin.lang().text(options.attacking()
                                ? "dummy.attacking.state-on" : "dummy.attacking.state-off"),
                        "",
                        plugin.lang().text("shared.click-toggle")));
        if (options.attacking()) {
            glow(attackIcon);
        }
        button(SLOT_ATTACKING, attackIcon, () -> {
            NpcOptions current = plugin.testServer().optionsOf(dummyId);
            if (current == null) {
                afterClick(back);
                return;
            }
            plugin.testServer().updateOptions(dummyId, current.withAttacking(!current.attacking()));
            refresh();
        });

        // 3. Knockback toggle
        ItemStack knockbackIcon = item(
                options.knockback() ? Material.SLIME_BALL : Material.ANVIL,
                heading(ChatColor.stripColor(plugin.lang().text("dummy.knockback.name"))),
                List.of(
                        plugin.lang().text(options.knockback()
                                ? "dummy.knockback.state-on" : "dummy.knockback.state-off"),
                        "",
                        plugin.lang().text("shared.click-toggle")));
        if (options.knockback()) {
            glow(knockbackIcon);
        }
        button(SLOT_KNOCKBACK, knockbackIcon, () -> {
            NpcOptions current = plugin.testServer().optionsOf(dummyId);
            if (current == null) {
                afterClick(back);
                return;
            }
            plugin.testServer().updateOptions(dummyId, current.withKnockback(!current.knockback()));
            refresh();
        });

        // 4. Invulnerable toggle
        ItemStack invulnIcon = item(
                options.invulnerable() ? Material.TOTEM_OF_UNDYING : Material.SHIELD,
                heading(ChatColor.stripColor(plugin.lang().text("dummy.invulnerable.name"))),
                List.of(
                        plugin.lang().text(options.invulnerable()
                                ? "dummy.invulnerable.state-on" : "dummy.invulnerable.state-off"),
                        "",
                        plugin.lang().text("shared.click-toggle")));
        if (options.invulnerable()) {
            glow(invulnIcon);
        }
        button(SLOT_INVULNERABLE, invulnIcon, () -> {
            NpcOptions current = plugin.testServer().optionsOf(dummyId);
            if (current == null) {
                afterClick(back);
                return;
            }
            plugin.testServer().updateOptions(dummyId, current.withInvulnerable(!current.invulnerable()));
            refresh();
        });

        // 4. Remove NPC
        button(SLOT_REMOVE, item(Material.BARRIER,
                        "§c" + ChatColor.stripColor(plugin.lang().text("dummy.remove.name")),
                        List.of(plugin.lang().text("dummy.remove.line1"))),
                () -> {
                    plugin.testServer().removeDummy(dummyId);
                    afterClick(back);
                });
    }

    private static String formatDecimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}
