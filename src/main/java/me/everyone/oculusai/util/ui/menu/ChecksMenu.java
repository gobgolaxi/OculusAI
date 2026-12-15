package me.everyone.oculusai.util.ui.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.util.ui.gui.Menu;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public final class ChecksMenu extends Menu {

    private static final int SLOT_HEADER = 4;
    private static final int SLOT_PREV = 38;
    private static final int SLOT_BACK = 40;
    private static final int SLOT_MOTION = 44;
    private static final int SLOT_NEXT = 42;

    private int page;

    public ChecksMenu(OculusAI plugin, Player viewer) {
        this(plugin, viewer, 0);
    }

    public ChecksMenu(OculusAI plugin, Player viewer, int page) {
        super(plugin, viewer);
        this.page = Math.max(0, page);
    }

    @Override
    protected String title() {
        return plugin.theme().title(plugin.lang().text("checks-menu.title"));
    }

    @Override
    protected int size() {
        return 45;
    }

    @Override
    protected boolean fillBackground() {
        return true;
    }

    @Override
    protected void build() {
        List<Check> checks = plugin.checks().all();
        int[] gridSlots = grid();
        int perPage = gridSlots.length;
        int totalPages = Math.max(1, (checks.size() + perPage - 1) / perPage);
        if (page >= totalPages) {
            page = totalPages - 1;
        }
        int start = page * perPage;
        int end = Math.min(checks.size(), start + perPage);
        List<Check> slice = checks.subList(start, end);

        List<String> headerLore = new ArrayList<>();
        headerLore.add(plugin.lang().text("checks-menu.registered",
                Map.of("value", Integer.toString(checks.size()))));
        headerLore.add(plugin.lang().text(plugin.config().analysisEnabled()
                ? "checks-menu.analysis-on" : "checks-menu.analysis-off"));
        if (totalPages > 1) {
            headerLore.add("&7Page &f" + (page + 1) + "&8/&7" + totalPages);
        }
        headerLore.add("");
        headerLore.add(plugin.lang().text("checks-menu.hint"));

        set(SLOT_HEADER, item(Material.COMPARATOR, plugin.lang().text("checks-menu.header"), headerLore));

        int[] slots = (totalPages == 1 && slice.size() <= 7) ? centred(2, slice.size()) : gridSlots;
        for (int i = 0; i < slice.size() && i < slots.length; i++) {
            Check check = slice.get(i);
            boolean enabled = enabled(check);
            ItemStack icon = item(icon(check),
                    heading(displayName(check)),
                    List.of(
                            plugin.lang().text(enabled
                                    ? "checks-menu.state-on" : "checks-menu.state-off"),
                            plugin.lang().text("checks-menu.left"),
                            plugin.lang().text("checks-menu.right")));
            if (enabled) {
                glow(icon);
            }
            toggle(slots[i], icon,
                    () -> setEnabled(check, !enabled),
                    () -> new CheckSettingsMenu(plugin, viewer, check.id()).open());
        }

        if (checks.isEmpty()) {
            set(22, item(Material.BARRIER, plugin.lang().text("checks-menu.empty"),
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

        boolean motion = plugin.config().motionFlagsEnabled();
        toggleButton(SLOT_MOTION, item(motion ? Material.REDSTONE_TORCH : Material.LEVER,
                heading(plugin.lang().text(motion ? "checks-menu.motion-disable" : "checks-menu.motion-enable")),
                List.of(plugin.lang().text("checks-menu.motion-hint"))), "checks.motion-flags", true);

        button(SLOT_BACK, item(Material.ARROW, plugin.lang().text("checks-menu.back"),
                List.of(plugin.lang().text("checks-menu.back-hint"))),
                () -> new ProtectionMenu(plugin, viewer).open());
    }

    private boolean enabled(Check check) {
        return plugin.getConfig().getBoolean(check.enabledPath(), true);
    }

    private void setEnabled(Check check, boolean value) {
        plugin.getConfig().set(check.enabledPath(), value);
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
        return Material.PAPER;
    }
}
