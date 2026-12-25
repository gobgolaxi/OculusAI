package me.everyone.oculusai.ui.menu;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.text.Msg;
import org.bukkit.Bukkit;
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
    private List<Integer> border = List.of();

    protected Menu(OculusAI plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    protected abstract String title();

    protected abstract int size();

    protected abstract void build();

    protected boolean showBorder() {
        return true;
    }

    protected boolean fillBackground() {
        return false;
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
        border = showBorder() ? perimeter(size() / 9) : List.of();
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
        Material[] colors = palette();
        ItemStack edge = glass(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack accent = glass(colors[0]);
        ItemStack highlight = glass(colors[1]);
        ItemStack background = fillBackground() ? glass(Material.GRAY_STAINED_GLASS_PANE) : null;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = content.get(slot);
            if (item == null && border.contains(slot)) {
                int column = slot % 9;
                boolean endRow = slot < 9 || slot >= inventory.getSize() - 9;
                item = endRow ? switch (column) {
                    case 0, 8 -> accent;
                    case 1, 7 -> highlight;
                    default -> edge;
                } : edge;
            }
            inventory.setItem(slot, item == null ? background : item);
        }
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
        if (slot >= 0 && slot < 54) {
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
        int rows = size() / 9;
        if (rows < 3) {
            int[] all = new int[size()];
            for (int i = 0; i < all.length; i++) {
                all[i] = i;
            }
            return all;
        }
        int[] slots = new int[(rows - 2) * 7];
        int at = 0;
        for (int row = 1; row < rows - 1; row++) {
            for (int column = 1; column <= 7; column++) {
                slots[at++] = row * 9 + column;
            }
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
        onClick(event);
    }

    protected final String heading(String text) {
        var theme = plugin.theme().current();
        return Msg.parse("<gradient:" + theme.primary() + ":" + theme.secondary() + "><bold>"
                + text + "</bold></gradient>");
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

    protected static ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) {
                meta.setLore(new ArrayList<>(lore));
            }
            for (ItemFlag flag : ItemFlag.values()) {
                meta.addItemFlags(flag);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    protected static ItemStack head(OfflinePlayer owner, String name, List<String> lore) {
        ItemStack stack = item(Material.PLAYER_HEAD, name, lore);
        if (stack.getItemMeta() instanceof SkullMeta meta) {
            meta.setOwningPlayer(owner);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private Material[] palette() {
        String theme = plugin.theme() == null || plugin.theme().current() == null
                ? "blue" : plugin.theme().current().id();
        return switch (theme) {
            case "orange" -> new Material[]{Material.ORANGE_STAINED_GLASS_PANE,
                    Material.YELLOW_STAINED_GLASS_PANE};
            case "blue" -> new Material[]{Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                    Material.CYAN_STAINED_GLASS_PANE};
            case "red" -> new Material[]{Material.RED_STAINED_GLASS_PANE,
                    Material.PINK_STAINED_GLASS_PANE};
            case "turquoise" -> new Material[]{Material.CYAN_STAINED_GLASS_PANE,
                    Material.LIGHT_BLUE_STAINED_GLASS_PANE};
            default -> new Material[]{Material.PURPLE_STAINED_GLASS_PANE,
                    Material.MAGENTA_STAINED_GLASS_PANE};
        };
    }

    private static ItemStack glass(Material material) {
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

    private static List<Integer> perimeter(int rows) {
        List<Integer> out = new ArrayList<>();
        if (rows < 3) {
            return out;
        }
        int last = rows - 1;
        for (int c = 0; c < 9; c++) {
            out.add(c);
        }
        for (int r = 1; r < last; r++) {
            out.add(r * 9 + 8);
        }
        for (int c = 8; c >= 0; c--) {
            out.add(last * 9 + c);
        }
        for (int r = last - 1; r >= 1; r--) {
            out.add(r * 9);
        }
        return out;
    }
}
