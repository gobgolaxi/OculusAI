package me.everyone.oculusai.ui.menu.tools;

import me.everyone.oculusai.ui.menu.Menu;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.npc.NpcOptions;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;

public final class DummyMenu extends Menu {

    private static final int SLOT_HP_MINUS = 10;
    private static final int SLOT_HP = 11;
    private static final int SLOT_HP_PLUS = 12;

    private static final int SLOT_DIST_MINUS = 14;
    private static final int SLOT_DIST = 15;
    private static final int SLOT_DIST_PLUS = 16;

    private static final int SLOT_SPEED_MINUS = 19;
    private static final int SLOT_SPEED = 20;
    private static final int SLOT_SPEED_PLUS = 21;

    private static final int SLOT_STATIONARY = 23;
    private static final int SLOT_INVULNERABLE = 24;
    private static final int SLOT_ATTACKING = 25;

    private static final int SLOT_JUMPING = 29;
    private static final int SLOT_KNOCKBACK = 31;
    private static final int SLOT_REMOVE = 33;
    private static final int SLOT_BACK = 48;

    private static final double DEFAULT_HEALTH = 20.0D;
    private static final double MIN_HEALTH = 1.0D;
    private static final double MAX_HEALTH = 2000.0D;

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
    protected void build() {
        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("shared.back"), null),
                () -> afterClick(back));
        NpcOptions options = plugin.testServer().optionsOf(dummyId);
        if (options == null) {
            viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("dummy.gone"));
            return;
        }

        double health = options.health() > 0 ? options.health() : DEFAULT_HEALTH;
        String hpKey = options.health() > 0 ? "dummy.hp.current" : "dummy.hp.default";
        set(SLOT_HP_MINUS, item(Material.RED_DYE, plugin.lang().text("dummy.hp.name"),
                List.of(plugin.lang().text("dummy.hp.line1"))));
        set(SLOT_HP, item(Material.PAPER, plugin.lang().text("dummy.hp.name"),
                List.of(
                        plugin.lang().text(hpKey, Map.of("value", trim(health))),
                        "",
                        plugin.lang().text("dummy.hp.line1"),
                        plugin.lang().text("dummy.hp.line2"))));
        set(SLOT_HP_PLUS, item(Material.LIME_DYE, plugin.lang().text("dummy.hp.name"),
                List.of(plugin.lang().text("dummy.hp.line2"))));

        set(SLOT_DIST_MINUS, item(Material.RED_DYE, plugin.lang().text("dummy.distance.name"),
                List.of(plugin.lang().text("dummy.distance.line1"))));
        set(SLOT_DIST, item(Material.BOW, plugin.lang().text("dummy.distance.name"),
                List.of(
                        plugin.lang().text("dummy.distance.current", Map.of("value", formatDecimal(options.distance()))),
                        "",
                        plugin.lang().text("dummy.distance.line1"),
                        plugin.lang().text("dummy.distance.line2"))));
        set(SLOT_DIST_PLUS, item(Material.LIME_DYE, plugin.lang().text("dummy.distance.name"),
                List.of(plugin.lang().text("dummy.distance.line2"))));

        set(SLOT_SPEED_MINUS, item(Material.RED_DYE, plugin.lang().text("dummy.speed.name"),
                List.of(plugin.lang().text("dummy.speed.line1"))));
        set(SLOT_SPEED, item(Material.FEATHER, plugin.lang().text("dummy.speed.name"),
                List.of(
                        plugin.lang().text("dummy.speed.current", Map.of("value", formatDecimal(options.speed()))),
                        "",
                        plugin.lang().text("dummy.speed.line1"),
                        plugin.lang().text("dummy.speed.line2"))));
        set(SLOT_SPEED_PLUS, item(Material.LIME_DYE, plugin.lang().text("dummy.speed.name"),
                List.of(plugin.lang().text("dummy.speed.line2"))));

        set(SLOT_STATIONARY, item(options.stationary() ? Material.BARRIER : Material.COMPASS,
                plugin.lang().text("dummy.stationary.name"),
                List.of(
                        plugin.lang().text(options.stationary()
                                ? "dummy.stationary.state-on" : "dummy.stationary.state-off"),
                        "",
                        plugin.lang().text("dummy.stationary.line1"),
                        "",
                        plugin.lang().text("shared.click-toggle"))));

        set(SLOT_INVULNERABLE, item(options.invulnerable() ? Material.TOTEM_OF_UNDYING : Material.IRON_SWORD,
                plugin.lang().text("dummy.invulnerable.name"),
                List.of(
                        plugin.lang().text(options.invulnerable()
                                ? "dummy.invulnerable.state-on" : "dummy.invulnerable.state-off"),
                        "",
                        plugin.lang().text("dummy.invulnerable.line1"),
                        "",
                        plugin.lang().text("shared.click-toggle"))));

        set(SLOT_ATTACKING, item(options.attacking() ? Material.IRON_SWORD : Material.WOODEN_SWORD,
                plugin.lang().text("dummy.attacking.name"),
                List.of(
                        plugin.lang().text(options.attacking()
                                ? "dummy.attacking.state-on" : "dummy.attacking.state-off"),
                        "",
                        plugin.lang().text("dummy.attacking.line1"),
                        "",
                        plugin.lang().text("shared.click-toggle"))));

        set(SLOT_JUMPING, item(options.jumping() ? Material.RABBIT_FOOT : Material.LEATHER_BOOTS,
                plugin.lang().text("dummy.jumping.name"),
                List.of(
                        plugin.lang().text(options.jumping()
                                ? "dummy.jumping.state-on" : "dummy.jumping.state-off"),
                        "",
                        plugin.lang().text("dummy.jumping.line1"),
                        "",
                        plugin.lang().text("shared.click-toggle"))));

        set(SLOT_KNOCKBACK, item(options.knockback() ? Material.SLIME_BALL : Material.SHIELD,
                plugin.lang().text("dummy.knockback.name"),
                List.of(
                        plugin.lang().text(options.knockback()
                                ? "dummy.knockback.state-on" : "dummy.knockback.state-off"),
                        "",
                        plugin.lang().text("dummy.knockback.line1"),
                        "",
                        plugin.lang().text("shared.click-toggle"))));

        set(SLOT_REMOVE, item(Material.BARRIER, plugin.lang().text("dummy.remove.name"),
                List.of(plugin.lang().text("dummy.remove.line1"))));
    }

    @Override
    protected boolean requiresInteractPermission() {
        return false;
    }

    @Override
    public void onClick(InventoryClickEvent event) {
        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT
                && click != ClickType.SHIFT_LEFT && click != ClickType.SHIFT_RIGHT) {
            return;
        }
        NpcOptions options = plugin.testServer().optionsOf(dummyId);
        if (options == null) {
            viewer.sendMessage(plugin.config().prefix() + plugin.lang().text("dummy.gone"));
            afterClick(back);
            return;
        }

        double health = options.health() > 0 ? options.health() : DEFAULT_HEALTH;
        boolean shift = event.getClick() == ClickType.SHIFT_LEFT || event.getClick() == ClickType.SHIFT_RIGHT;
        boolean right = event.getClick() == ClickType.RIGHT || event.getClick() == ClickType.SHIFT_RIGHT;

        boolean handled = true;
        switch (event.getSlot()) {
            case SLOT_HP_MINUS -> plugin.testServer().updateOptions(dummyId,
                    options.withHealth(clampHealth(health - (shift ? 10.0D : 1.0D))));
            case SLOT_HP_PLUS -> plugin.testServer().updateOptions(dummyId,
                    options.withHealth(clampHealth(health + (shift ? 10.0D : 1.0D))));
            case SLOT_HP -> {
                double delta = (shift ? 10.0D : 1.0D) * (right ? 1.0D : -1.0D);
                plugin.testServer().updateOptions(dummyId, options.withHealth(clampHealth(health + delta)));
            }
            case SLOT_DIST_MINUS -> plugin.testServer().updateOptions(dummyId,
                    options.withDistance(NpcOptions.clampDistance(options.distance() - (shift ? 0.5D : 0.1D))));
            case SLOT_DIST_PLUS -> plugin.testServer().updateOptions(dummyId,
                    options.withDistance(NpcOptions.clampDistance(options.distance() + (shift ? 0.5D : 0.1D))));
            case SLOT_DIST -> {
                double delta = (shift ? 0.5D : 0.1D) * (right ? 1.0D : -1.0D);
                plugin.testServer().updateOptions(dummyId,
                        options.withDistance(NpcOptions.clampDistance(options.distance() + delta)));
            }
            case SLOT_SPEED_MINUS -> plugin.testServer().updateOptions(dummyId,
                    options.withSpeed(Math.max(NpcOptions.MIN_SPEED, options.speed() - (shift ? 0.25D : 0.1D))));
            case SLOT_SPEED_PLUS -> plugin.testServer().updateOptions(dummyId,
                    options.withSpeed(NpcOptions.clampSpeed(options.speed() + (shift ? 0.25D : 0.1D))));
            case SLOT_SPEED -> {
                double delta = (shift ? 0.25D : 0.1D) * (right ? 1.0D : -1.0D);
                plugin.testServer().updateOptions(dummyId,
                        options.withSpeed(Math.max(NpcOptions.MIN_SPEED, options.speed() + delta)));
            }
            case SLOT_STATIONARY -> plugin.testServer().updateOptions(dummyId,
                    options.withStationary(!options.stationary()));
            case SLOT_INVULNERABLE -> plugin.testServer().updateOptions(dummyId,
                    options.withInvulnerable(!options.invulnerable()));
            case SLOT_ATTACKING -> plugin.testServer().updateOptions(dummyId,
                    options.withAttacking(!options.attacking()));
            case SLOT_JUMPING -> plugin.testServer().updateOptions(dummyId,
                    options.withJumping(!options.jumping()));
            case SLOT_KNOCKBACK -> plugin.testServer().updateOptions(dummyId,
                    options.withKnockback(!options.knockback()));
            case SLOT_REMOVE -> {
                viewer.playSound(viewer.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 0.4F, 1.2F);
                plugin.testServer().removeDummy(dummyId);
                afterClick(back);
                return;
            }
            default -> handled = false;
        }
        if (handled) {
            viewer.playSound(viewer.getLocation(), org.bukkit.Sound.UI_BUTTON_CLICK, 0.4F, 1.6F);
            refresh();
        }
    }

    private static double clampHealth(double value) {
        return Math.max(MIN_HEALTH, Math.min(MAX_HEALTH, value));
    }

    private static String trim(double value) {
        return value == Math.rint(value) ? Long.toString((long) value) : Double.toString(value);
    }

    private static String formatDecimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value).replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}
