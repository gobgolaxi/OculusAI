package me.everyone.oculusai.player;

import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

public final class SetupNotifier implements Service, Listener {

    private static final long JOIN_DELAY_TICKS = 40L;
    private static final long REMINDER_TICKS = 20L * 3L;

    private final OculusAI plugin;
    private TickLoop.Handle reminder;

    public SetupNotifier(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        if (plugin.config().connected()) {
            return;
        }
        console();
        reminder = plugin.ticks().every(REMINDER_TICKS, () -> {
            if (plugin.config().connected()) {
                stop();
                return;
            }
            console();
            broadcastChat();
        });
    }

    @Override
    public void disable() {
        org.bukkit.event.HandlerList.unregisterAll(this);
        stop();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (!plugin.config().connected()) {
            if (canNotify(event.getPlayer())) {
                plugin.mainThread().after(() -> notify(event.getPlayer()), JOIN_DELAY_TICKS);
            }
            return;
        }
        plugin.mainThread().after(() -> plugin.api().notifyExpiryOnJoin(event.getPlayer()), JOIN_DELAY_TICKS);
    }

    private static boolean canNotify(Player player) {
        return player.isOp()
                || player.hasPermission("oculusai.alerts")
                || player.hasPermission("oculusai.command")
                || player.hasPermission("oculusai.connect");
    }

    private void broadcastChat() {
        String message = plugin.config().prefix()
                + plugin.lang().text("setup.not-connected")
                + " "
                + plugin.lang().text("setup.command", Map.of("value", "/ai connect"));
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (canNotify(player)) {
                player.sendMessage(message);
            }
        }
    }

    public void notify(Player player) {
        if (plugin.config().connected() || !player.isOnline()) {
            return;
        }
        String site = plugin.config().site();
        player.sendMessage(plugin.config().prefix() + plugin.lang().text("setup.not-connected"));
        player.sendMessage(plugin.config().prefix() + plugin.lang().text("setup.how"));

        TextComponent link = new TextComponent(TextComponent.fromLegacyText(
                plugin.config().prefix() + Msg.parse(plugin.theme().resolveAccent("<accent><u>" + site))));
        link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, site));
        link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                new Text(TextComponent.fromLegacyText(
                        Msg.parse(plugin.lang().text("setup.hover"))))));
        player.spigot().sendMessage(link);
        player.sendMessage(plugin.config().prefix()
                + plugin.lang().text("setup.command", Map.of("value", "/ai connect")));
    }

    private void console() {
        plugin.getLogger().warning(plugin.lang().plain("setup.not-connected")
                + " " + plugin.lang().plain("setup.command").replace("%value%", "/ai connect")
                + " (" + plugin.config().site() + ")");
    }

    private void stop() {
        if (reminder != null) {
            reminder.cancel();
            reminder = null;
        }
    }
}
