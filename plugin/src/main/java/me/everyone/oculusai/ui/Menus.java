package me.everyone.oculusai.ui;

import me.everyone.oculusai.core.Service;
import com.google.gson.JsonObject;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.ui.menu.checks.ChecksMenu;
import me.everyone.oculusai.ui.menu.checks.PunishmentMenu;
import me.everyone.oculusai.ui.menu.DashboardMenu;
import me.everyone.oculusai.ui.menu.monitor.HistoryMenu;
import me.everyone.oculusai.ui.menu.monitor.PlayersMenu;
import me.everyone.oculusai.ui.menu.Menu;
import me.everyone.oculusai.ui.menu.monitor.SessionsMenu;
import me.everyone.oculusai.ui.menu.tools.SettingsMenu;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

public final class Menus implements Service, Listener {

    private final OculusAI plugin;
    private volatile JsonObject lastStatus;
    private volatile JsonObject lastSessions;

    public Menus(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void disable() {
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    public void openDashboard(Player player) {
        plugin.mainThread().run(
                () -> new DashboardMenu(plugin, player).open());
    }

    public void openSettings(Player player) {
        plugin.mainThread().run(
                () -> new SettingsMenu(plugin, player).open());
    }

    public void openPunishments(Player player) {
        plugin.mainThread().run(
                () -> new PunishmentMenu(plugin, player, () -> openDashboard(player)).open());
    }

    public void openChecks(Player player) {
        plugin.mainThread().run(
                () -> new ChecksMenu(plugin, player).open());
    }

    public void refreshStatus(Player player, Menu menu) {
        plugin.datasets().status().thenAccept(status -> {
            lastStatus = status;
            plugin.mainThread().run( menu::refresh);
        });
    }

    public void openSessions(Player player) {
        plugin.api().sessions().thenAccept(sessions -> {
            lastSessions = sessions;
            plugin.mainThread().run(
                    () -> new SessionsMenu(plugin, player).open());
        });
    }

    public void refreshSessions(Player player, Menu menu) {
        plugin.api().sessions().thenAccept(sessions -> {
            lastSessions = sessions;
            plugin.mainThread().run( menu::refresh);
        });
    }

    public void openHistory(Player viewer, PlayerData target) {
        openHistory(viewer, target.uuid(), target.name());
    }

    public void openHistory(Player viewer, UUID targetId, String targetName) {
        plugin.worker().execute(() -> {
            plugin.history().preload(targetId, targetName);
            plugin.mainThread().run(() -> new PlayersMenu(plugin, viewer).openProfile(targetId, targetName));
        });
    }

    public void openJournal(Player viewer, UUID targetId, String targetName) {
        plugin.worker().execute(() -> {
            plugin.history().preload(targetId, targetName);
            plugin.mainThread().run(
                    () -> new HistoryMenu(plugin, viewer, targetId, targetName, 0).open());
        });
    }

    public JsonObject lastStatus() {
        return lastStatus;
    }

    public JsonObject lastSessions() {
        return lastSessions;
    }

    private Menu topMenu(Inventory top) {
        if (top == null) {
            return null;
        }
        InventoryHolder holder = top.getHolder();
        return holder instanceof Menu menu ? menu : null;
    }

    private void purgeMenuItems(Player player) {
        if (player == null) {
            return;
        }
        PlayerInventory inv = player.getInventory();
        boolean removed = false;
        for (int i = 0; i < inv.getSize(); i++) {
            if (Menu.isMenuItem(plugin, inv.getItem(i))) {
                inv.setItem(i, null);
                removed = true;
            }
        }
        ItemStack cursor = player.getItemOnCursor();
        if (Menu.isMenuItem(plugin, cursor)) {
            player.setItemOnCursor(null);
            removed = true;
        }
        if (removed) {
            player.updateInventory();
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        Menu menu = topMenu(top);
        if (menu == null) {
            if (Menu.isMenuItem(plugin, event.getCurrentItem()) || Menu.isMenuItem(plugin, event.getCursor())) {
                event.setCancelled(true);
                event.setResult(Event.Result.DENY);
                if (event.getWhoClicked() instanceof Player player) {
                    purgeMenuItems(player);
                }
            }
            return;
        }
        event.setCancelled(true);
        event.setResult(Event.Result.DENY);
        if (event.getClickedInventory() != top) {
            return;
        }
        menu.handleClick(event);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCreative(InventoryCreativeEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (topMenu(top) != null
                || Menu.isMenuItem(plugin, event.getCursor())
                || Menu.isMenuItem(plugin, event.getCurrentItem())) {
            event.setCancelled(true);
            event.setResult(Event.Result.DENY);
            event.setCursor(null);
            if (event.getWhoClicked() instanceof Player player) {
                plugin.platform().onEntity(player, () -> purgeMenuItems(player));
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (topMenu(event.getView().getTopInventory()) != null
                || Menu.isMenuItem(plugin, event.getOldCursor())
                || Menu.isMenuItem(plugin, event.getCursor())) {
            event.setCancelled(true);
            event.setResult(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMove(InventoryMoveItemEvent event) {
        if (topMenu(event.getSource()) != null
                || topMenu(event.getDestination()) != null
                || Menu.isMenuItem(plugin, event.getItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (topMenu(player.getOpenInventory().getTopInventory()) != null
                || Menu.isMenuItem(plugin, event.getMainHandItem())
                || Menu.isMenuItem(plugin, event.getOffHandItem())) {
            event.setCancelled(true);
            purgeMenuItems(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (Menu.isMenuItem(plugin, event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            event.getItemDrop().remove();
            purgeMenuItems(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (topMenu(event.getInventory()) != null && event.getPlayer() instanceof Player player) {
            plugin.platform().onEntity(player, () -> {
                purgeMenuItems(player);
                player.updateInventory();
            });
        }
    }
}
