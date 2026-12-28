package me.everyone.oculusai.ui.menu;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.ui.menu.monitor.MonitoringMenu;
import me.everyone.oculusai.ui.menu.tools.SettingsMenu;
import me.everyone.oculusai.ui.menu.tools.ToolsMenu;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;

public abstract class Menu implements InventoryHolder {

    public record Click(InventoryClickEvent event, boolean right, boolean shift) {
    }

    private record Button(ItemStack item, Consumer<Click> action) {
    }

    private static final Method HIDE_TOOLTIP = hideTooltipMethod();
    private static final Enchantment GLOW = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));

    protected final OculusAI plugin;
    protected final Player viewer;
    private Inventory inventory;
    private final Map<Integer, Button> buttons = new HashMap<>();
    private final Map<Integer, ItemStack> content = new HashMap<>();
    protected static final int PER_PAGE = 24;

    protected enum Section {
        HOME, MONITOR, PROTECTION, SETTINGS, TOOLS
    }

    protected Menu(OculusAI plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    protected abstract String title();

    protected abstract void build();

    protected abstract Section section();

    protected final int size() {
        return 36;
    }

    protected boolean customLayout() {
        return false;
    }

    private static final int MAX_TITLE_LABEL = 16;

    protected final String panelTitle(String label) {
        String clean = ChatColor.stripColor(label == null ? "" : label).trim();
        if (clean.length() > MAX_TITLE_LABEL) {
            clean = clean.substring(0, MAX_TITLE_LABEL - 1).trim() + "…";
        }
        return "§8OculusAI §7· §0" + clean;
    }

    protected void onClick(InventoryClickEvent event) {
    }

    protected final void afterClick(Runnable action) {
        plugin.mainThread().after(() -> plugin.platform().onEntity(viewer, () -> {
            if (viewer.getOpenInventory().getTopInventory() == inventory) {
                action.run();
            }
        }), 1L);
    }

    public final void open() {
        inventory = Bukkit.createInventory(this, size(), title());
        refresh();
        plugin.platform().onEntity(viewer, () -> {
            viewer.openInventory(inventory);
            viewer.playSound(viewer.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.4F, 1.4F);
        });
    }

    public final void refresh() {
        if (inventory == null) {
            return;
        }
        content.clear();
        buttons.clear();
        build();
        if (!customLayout()) {
            navigation();
        }
        ItemStack bottom = glass(Material.BLACK_STAINED_GLASS_PANE);
        NamespacedKey tag = menuItemKey(plugin);
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack stack = content.getOrDefault(slot, slot >= size() - 9 ? bottom : null);
            inventory.setItem(slot, markMenuItem(stack, tag));
        }
    }

    public static NamespacedKey menuItemKey(OculusAI plugin) {
        return new NamespacedKey(plugin, "menu_item");
    }

    public static boolean isMenuItem(OculusAI plugin, ItemStack stack) {
        if (stack == null || stack.getType().isAir() || !stack.hasItemMeta()) {
            return false;
        }
        ItemMeta meta = stack.getItemMeta();
        return meta != null && meta.getPersistentDataContainer().has(menuItemKey(plugin), PersistentDataType.BYTE);
    }

    private static ItemStack markMenuItem(ItemStack stack, NamespacedKey key) {
        if (stack == null || stack.getType().isAir()) {
            return stack;
        }
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            copy.setItemMeta(meta);
        }
        return copy;
    }

    private void navigation() {
        if (requiresInteractPermission() || viewer.isOp() || viewer.hasPermission("oculusai.menu") || viewer.hasPermission("oculusai.admin")) {
            category(0, Section.MONITOR, Material.ENDER_EYE, "category.monitoring.title",
                    () -> new MonitoringMenu(plugin, viewer).open());
            category(9, Section.SETTINGS, Material.COMPARATOR, "category.interface.title",
                    () -> new SettingsMenu(plugin, viewer).open());
            category(18, Section.TOOLS, Material.ANVIL, "category.tools.title",
                    () -> new ToolsMenu(plugin, viewer).open());
        }
        if (!content.containsKey(31)) {
            button(31, item(Material.COMPASS, plugin.lang().text("shared.refresh"), null), this::refresh);
        }
        if (!content.containsKey(32)) {
            button(32, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                    () -> afterClick(viewer::closeInventory));
        }
        ItemStack filler = glass(Material.BLACK_STAINED_GLASS_PANE);
        for (int slot = 0; slot < size(); slot++) {
            if (slot % 9 == 0 && slot < size() - 9) {
                content.putIfAbsent(slot, filler);
            }
        }
    }

    protected final void footer(int page, int last, Runnable back, java.util.function.IntConsumer change) {
        int center = size() - 5;
        if (page > 0) {
            button(center - 2, item(Material.ARROW, plugin.theme().accent("« " + page), null), () -> {
                change.accept(page - 1);
                refresh();
            });
        }
        button(size() - 9, item(Material.ARROW, plugin.lang().text("shared.back"), null), () -> afterClick(back));
        pageControl(page, last + 1, this::refresh);
        button(center + 1, item(Material.BARRIER, plugin.lang().text("shared.close"), null),
                () -> afterClick(viewer::closeInventory));
        if (page < last) {
            button(center + 2, item(Material.ARROW, plugin.theme().accent((page + 2) + " »"), null), () -> {
                change.accept(page + 1);
                refresh();
            });
        }
    }

    protected final void pageControl(int page, int total, Runnable refreshPage) {
        String counter = plugin.theme().accent(Integer.toString(page + 1)) + " §8/ §7" + total;
        button(size() - 5, item(Material.COMPASS, counter, List.of(plugin.lang().text("shared.refresh"))), refreshPage);
    }

    private void category(int slot, Section target, Material material, String key, Runnable action) {
        String label = ChatColor.stripColor(plugin.lang().text(key));
        boolean active = section() == target;
        ItemStack icon = item(material, active ? plugin.theme().accent(label) : "§f" + label, null);
        button(slot, active ? glow(icon) : icon, () -> afterClick(action));
    }

    @Override
    public final Inventory getInventory() {
        return inventory;
    }

    protected final void button(int slot, ItemStack item, Runnable action) {
        button(slot, item, click -> action.run());
    }

    protected final void button(int slot, ItemStack item, Consumer<Click> action) {
        set(slot, item);
        if (slot >= 0 && slot < inventory.getSize()) {
            buttons.put(slot, new Button(item, action));
        }
    }

    protected final void rightClick(int slot, ItemStack item, Runnable action) {
        button(slot, item, click -> {
            if (click.right()) {
                action.run();
            }
        });
    }

    protected final void toggle(int slot, ItemStack item, Runnable toggle, Runnable settings) {
        button(slot, item, click -> {
            if (click.right() && settings != null) {
                settings.run();
            } else if (!click.right()) {
                toggle.run();
            }
        });
    }

    protected final void set(int slot, ItemStack item) {
        if (inventory == null || slot < 0 || slot >= inventory.getSize()) {
            return;
        }
        if (item == null) {
            content.remove(slot);
        } else {
            content.put(slot, item);
        }
    }

    protected final int[] grid() {
        int[] slots = new int[PER_PAGE];
        for (int index = 0; index < slots.length; index++) {
            slots[index] = index + 1 + index / 8;
        }
        return slots;
    }

    protected final int gridIndex(int slot) {
        int[] grid = grid();
        for (int i = 0; i < grid.length; i++) {
            if (grid[i] == slot) {
                return i;
            }
        }
        return -1;
    }

    protected static int[] centred(int row, int count) {
        int n = Math.max(0, Math.min(7, count));
        int[] columns = switch (n) {
            case 1 -> new int[]{4};
            case 2 -> new int[]{3, 5};
            case 3 -> new int[]{3, 4, 5};
            case 4 -> new int[]{2, 3, 5, 6};
            case 5 -> new int[]{2, 3, 4, 5, 6};
            case 6 -> new int[]{1, 2, 3, 5, 6, 7};
            case 7 -> new int[]{1, 2, 3, 4, 5, 6, 7};
            default -> new int[0];
        };
        int[] slots = new int[columns.length];
        for (int i = 0; i < columns.length; i++) {
            slots[i] = row * 9 + columns[i];
        }
        return slots;
    }

    protected final void toggleButton(int slot, ItemStack item, String path, boolean fallback) {
        button(slot, item, () -> {
            plugin.getConfig().set(path, !plugin.getConfig().getBoolean(path, fallback));
            plugin.saveConfig();
            plugin.reloadEverything();
            refresh();
        });
    }

    protected boolean requiresInteractPermission() {
        return true;
    }

    public final void handleClick(InventoryClickEvent event) {
        if (requiresInteractPermission()
                && !viewer.isOp()
                && !viewer.hasPermission("oculusai.menu.interact")
                && !viewer.hasPermission("oculusai.admin")) {
            viewer.playSound(viewer.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.5F, 0.7F);
            viewer.sendMessage(Msg.parse(plugin.config().prefix() + "<red>У вас нет права <white>oculusai.menu.interact <red>для взаимодействия с меню."));
            return;
        }
        Button button = buttons.get(event.getSlot());
        if (button != null) {
            viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.4F, 1.6F);
            button.action().accept(new Click(event,
                    event.getClick() == ClickType.RIGHT || event.getClick() == ClickType.SHIFT_RIGHT,
                    event.getClick() == ClickType.SHIFT_LEFT || event.getClick() == ClickType.SHIFT_RIGHT));
            return;
        }
        if (content.containsKey(event.getSlot())) {
            onClick(event);
        }
    }

    protected final String heading(String text) {
        return plugin.theme().accent(ChatColor.stripColor(text == null ? "" : text));
    }

    protected static String divider() {
        return Msg.parse("<dark_gray>────────────────");
    }

    protected static ItemStack glow(ItemStack stack) {
        if (stack == null || GLOW == null) {
            return stack;
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.addEnchant(GLOW, 1, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    protected final ItemStack item(Material material, String name, List<String> lore) {
        String bar = plugin.theme().accent("┃");
        return namedItem(material, name.contains("┃") ? name : bar + " §f" + name, lore);
    }

    protected static ItemStack namedItem(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) {
                List<String> lines = new ArrayList<>();
                for (String line : lore) {
                    lines.add(line.isBlank() || line.contains("┃") || line.contains("§m")
                            ? line : "§8┃ §7" + line);
                }
                meta.setLore(lines);
            }
            for (ItemFlag flag : ItemFlag.values()) {
                meta.addItemFlags(flag);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    protected final ItemStack head(OfflinePlayer owner, String name, List<String> lore) {
        ItemStack stack = item(Material.PLAYER_HEAD, name, lore);
        if (stack.getItemMeta() instanceof SkullMeta meta) {
            meta.setOwningPlayer(owner);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    protected static ItemStack glass(Material material) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        if (HIDE_TOOLTIP != null) {
            try {
                HIDE_TOOLTIP.invoke(meta, true);
            } catch (ReflectiveOperationException ignored) {
                meta.setDisplayName(" ");
            }
        } else {
            meta.setDisplayName(" ");
        }
        stack.setItemMeta(meta);
        return stack;
    }

    private static Method hideTooltipMethod() {
        try {
            return ItemMeta.class.getMethod("setHideTooltip", boolean.class);
        } catch (NoSuchMethodException olderServer) {
            return null;
        }
    }
}
