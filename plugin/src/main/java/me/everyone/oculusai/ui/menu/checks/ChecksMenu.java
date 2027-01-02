package me.everyone.oculusai.ui.menu.checks;

import me.everyone.oculusai.ui.menu.Menu;
import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.check.Checks;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class ChecksMenu extends Menu {

    private static final int SLOT_PREV = 29;
    private static final int SLOT_BACK = 27;
    private static final int SLOT_NEXT = 33;

    @Override protected boolean customLayout() { return true; }

    private int page;
    private final Runnable back;

    public ChecksMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, 0);
    }

    public ChecksMenu(OculusAI plugin, Player viewer, int page) {
        this(plugin, viewer, page, () -> new ProtectionMenu(plugin, viewer).open());
    }

    public ChecksMenu(OculusAI plugin, Player viewer, Runnable back) {
        this(plugin, viewer, 0, back);
    }

    private ChecksMenu(OculusAI plugin, Player viewer, int page, Runnable back) {
        super(plugin, viewer);
        this.back = back;
        this.page = Math.max(0, page);
    }

    @Override
    protected String title() {
        return panelTitle(plugin.lang().text("checks-menu.title"));
    }

    @Override
    protected Section section() {
        return Section.PROTECTION;
    }

    @Override
    protected void build() {
        List<Check> checks = plugin.checks().all();
        int[] gridSlots = centred(1, 7);
        int perPage = gridSlots.length;
        int totalPages = Math.max(1, (checks.size() + perPage - 1) / perPage);
        if (page >= totalPages) {
            page = totalPages - 1;
        }
        int start = page * perPage;
        int end = Math.min(checks.size(), start + perPage);
        List<Check> slice = checks.subList(start, end);

        button(31, item(Material.COMPASS, plugin.lang().text("shared.refresh"),
                totalPages > 1 ? List.of("§f" + (page + 1) + " / " + totalPages) : null), this::refresh);
        button(32, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                () -> afterClick(viewer::closeInventory));
        int[] slots = (totalPages == 1 && slice.size() <= 7) ? centred(1, slice.size()) : gridSlots;
        for (int i = 0; i < slice.size() && i < slots.length; i++) {
            Check check = slice.get(i);
            boolean enabled = enabled(check);
            ItemStack icon = item(icon(check),
                    heading(displayName(check)),
                    List.of(plugin.lang().text(enabled ? "checks-menu.state-on" : "checks-menu.state-off")));
            if (enabled) {
                glow(icon);
            }
            toggle(slots[i], icon,
                    () -> setEnabled(check, !enabled),
                    () -> new CheckSettingsMenu(plugin, viewer, check.id()).open());
        }

        if (checks.isEmpty()) {
            set(13, item(Material.BARRIER, plugin.lang().text("checks-menu.empty"),
                    List.of(plugin.lang().text("checks-menu.empty-hint"))));
        }

        if (page > 0) {
            button(SLOT_PREV, item(Material.ARROW,
                    heading("« " + page + "/" + totalPages),
                    List.of()),
                    () -> {
                        page--;
                        refresh();
                    });
        }
        if (page + 1 < totalPages) {
            button(SLOT_NEXT, item(Material.ARROW,
                    heading((page + 2) + "/" + totalPages + " »"),
                    List.of()),
                    () -> {
                        page++;
                        refresh();
                    });
        }

        button(28, item(Material.EGG, heading("ru".equalsIgnoreCase(plugin.config().language())
                        ? "Троллинг" : "Troll Menu"), List.of("§7/ai troll")),
                () -> afterClick(() -> new MitigationMenu(plugin, viewer, this::open).open()));
        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("checks-menu.back"),
                List.of(plugin.lang().text("checks-menu.back-hint"))),
                () -> afterClick(back));
    }

    private boolean enabled(Check check) {
        return check.enabled(plugin.getConfig());
    }

    private void setEnabled(Check check, boolean value) {
        plugin.getConfig().set(check.enabledPath(), value);
        if (value && plugin.checks().movement().contains(check)) {
            plugin.getConfig().set(Checks.MOVEMENT_PATH, true);
        }
        plugin.saveConfig();
        plugin.reloadEverything();
        refresh();
    }

    private String displayName(Check check) {
        return switch (check.id().toLowerCase(Locale.ROOT)) {
            case "aim" -> "neuro";
            case "crystal" -> "neuro_crystal";
            case "crystalpredict" -> "crystal_predict";
            default -> check.id().toLowerCase(Locale.ROOT);
        };
    }

    private Material icon(Check check) {
        return switch (check.id()) {
            case "crystal" -> Material.END_CRYSTAL;
            case "simulation" -> Material.FEATHER;
            case "timer" -> Material.CLOCK;
            case "groundspoof" -> Material.GRASS_BLOCK;
            case "inventorymove" -> Material.CHEST;
            case "inventoryswap" -> Material.HOPPER;
            case "multiactions" -> Material.SHIELD;
            case "blink" -> Material.ENDER_PEARL;
            case "badpackets" -> Material.PAPER;
            case "velocity" -> Material.PISTON;
            case "hitbox" -> Material.TARGET;
            case "reach" -> Material.BOW;
            case "wallhit" -> Material.BRICKS;
            case "blockreach" -> Material.IRON_PICKAXE;
            case "vehicle" -> Material.OAK_BOAT;
            case "nopush" -> Material.RABBIT_FOOT;
            case "fastbreak" -> Material.GOLDEN_PICKAXE;
            case "fastplace" -> Material.SCAFFOLDING;
            case "fastuse" -> Material.EXPERIENCE_BOTTLE;
            case "criticals" -> Material.DIAMOND_AXE;
            case "keepsprint" -> Material.SUGAR;
            case "autototem" -> Material.TOTEM_OF_UNDYING;
            case "backtrack" -> Material.COMPASS;
            case "strafe" -> Material.PHANTOM_MEMBRANE;
            case "direction" -> Material.LEAD;
            case "airstuck" -> Material.LIGHT_WEIGHTED_PRESSURE_PLATE;
            default -> Material.DIAMOND_SWORD;
        };
    }
}
