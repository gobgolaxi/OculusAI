package me.everyone.oculusai.util.ui.gui;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.core.Platform;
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

    private static final int REVEAL_STEP_TICKS = 1;
    private static final int SNAKE_STEP_TICKS = 2;
    private static final int FLICKER_TICKS = 10;
    private static final int OPEN_GRACE_TICKS = 40;
    private static final Method HIDE_TOOLTIP = hideTooltipMethod();
    private static final Enchantment GLOW = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));

    protected final OculusAI plugin;
    protected final Player viewer;
    private Inventory inventory;
    private final Map<Integer, Button> buttons = new HashMap<>();
    private final Map<Integer, ItemStack> content = new HashMap<>();
    private final Set<Integer> pulsing = new HashSet<>();
    private List<Integer> border = List.of();
    private Platform.Cancellable task;
    private boolean revealed;
    private boolean seenOpen;
    private int tick;

    protected Menu(OculusAI plugin, Player viewer) {
        this.plugin = plugin;
        this.viewer = viewer;
    }

    protected abstract String title();

    protected abstract int size();

    protected abstract void build();

    protected boolean fillBackground() {
        return false;
    }

    protected void onClick(InventoryClickEvent event) {
    }

    public final void open() {
        inventory = Bukkit.createInventory(this, size(), title());
        border = perimeter(size() / 9);
        rebuild();
        revealed = false;
        seenOpen = false;
        tick = 0;
        plugin.platform().onEntity(viewer, () -> {
            Menu previous = viewer.getOpenInventory().getTopInventory().getHolder() instanceof Menu open
                    && open.getClass() == getClass() ? open : null;
            if (previous != null) {
                revealed = true;
                tick = previous.tick;
                previous.stop();
            }
            viewer.openInventory(inventory);
            if (previous != null) {
                paintAll();
            } else {
                viewer.playSound(viewer.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.5F, 1.4F);
            }
            stop();
            task = plugin.platform().entityRepeating(viewer, 1L, 1L, this::animate);
        });
    }

    public final void refresh() {
        if (inventory == null) {
            return;
        }
        rebuild();
        if (revealed) {
            paintAll();
        }
    }

    private void rebuild() {
        content.clear();
        buttons.clear();
        pulsing.clear();
        build();
    }

    private void stop() {
        if (task != null) {
            task.cancel();
            task = null;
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
        if (revealed) {
            inventory.setItem(slot, item);
        }
    }

    protected final void pulse(int slot) {
        pulsing.add(slot);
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

    private void animate() {
        boolean open = viewer.isOnline() && viewer.getOpenInventory().getTopInventory() == inventory;
        if (open) {
            seenOpen = true;
        } else if (seenOpen || tick > OPEN_GRACE_TICKS || !viewer.isOnline()) {
            stop();
            return;
        }
        tick++;
        if (!open) {
            return;
        }
        if (!revealed) {
            reveal();
            return;
        }
        if (tick % SNAKE_STEP_TICKS == 0) {
            paintBorder();
        }
        if (!pulsing.isEmpty() && tick % FLICKER_TICKS == 0) {
            flicker();
        }
    }

    private void reveal() {
        if (tick % REVEAL_STEP_TICKS != 0) {
            return;
        }
        int step = tick / REVEAL_STEP_TICKS - 1;
        if (step > 4) {
            revealed = true;
            tick = 0;
            paintAll();
            viewer.playSound(viewer.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7F, 1.6F);
            return;
        }
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            if (Math.abs(slot % 9 - 4) == step) {
                ItemStack item = content.get(slot);
                inventory.setItem(slot, item != null ? item
                        : border.contains(slot) ? glass(Material.BLACK_STAINED_GLASS_PANE)
                        : fillBackground() ? glass(Material.GRAY_STAINED_GLASS_PANE) : null);
            }
        }
        viewer.playSound(viewer.getLocation(), Sound.BLOCK_NOTE_BLOCK_HAT, 0.25F, 1.0F + step * 0.15F);
    }

    private void paintAll() {
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack item = content.get(slot);
            if (item != null) {
                inventory.setItem(slot, item);
            } else if (!border.contains(slot)) {
                inventory.setItem(slot, fillBackground() ? glass(Material.GRAY_STAINED_GLASS_PANE) : null);
            }
        }
        paintBorder();
    }

    private void paintBorder() {
        int n = border.size();
        if (n == 0) {
            return;
        }
        Material[] palette = palette();
        int head = (tick / SNAKE_STEP_TICKS) % n;
        int opposite = (head + n / 2) % n;
        for (int i = 0; i < n; i++) {
            int slot = border.get(i);
            if (content.containsKey(slot)) {
                continue;
            }
            int behind = Math.min((head - i + n) % n, (opposite - i + n) % n);
            Material glass = behind < palette.length ? palette[behind] : Material.BLACK_STAINED_GLASS_PANE;
            ItemStack current = inventory.getItem(slot);
            if (current == null || current.getType() != glass) {
                inventory.setItem(slot, glass(glass));
            }
        }
    }

    private Material[] palette() {
        String theme = plugin.theme() == null || plugin.theme().current() == null
                ? "aurora" : plugin.theme().current().id();
        return switch (theme) {
            case "ember" -> new Material[]{Material.RED_STAINED_GLASS_PANE,
                    Material.ORANGE_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE};
            case "ocean" -> new Material[]{Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                    Material.CYAN_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE};
            case "rose" -> new Material[]{Material.PINK_STAINED_GLASS_PANE,
                    Material.MAGENTA_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE};
            case "mint" -> new Material[]{Material.LIME_STAINED_GLASS_PANE,
                    Material.GREEN_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE};
            case "midnight" -> new Material[]{Material.BLUE_STAINED_GLASS_PANE,
                    Material.CYAN_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE};
            default -> new Material[]{Material.PURPLE_STAINED_GLASS_PANE,
                    Material.MAGENTA_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE};
        };
    }

    private void flicker() {
        if (GLOW == null) {
            return;
        }
        boolean on = (tick / FLICKER_TICKS) % 2 == 0;
        for (int slot : pulsing) {
            ItemStack item = inventory.getItem(slot);
            if (item == null || item.getType().isAir()) {
                continue;
            }
            ItemMeta meta = item.getItemMeta();
            if (meta == null) {
                continue;
            }
            if (on) {
                meta.addEnchant(GLOW, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            } else {
                meta.removeEnchant(GLOW);
            }
            item.setItemMeta(meta);
            inventory.setItem(slot, item);
        }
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
