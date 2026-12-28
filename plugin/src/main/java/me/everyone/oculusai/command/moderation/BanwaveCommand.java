package me.everyone.oculusai.command.moderation;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.punishment.Punishments;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.ui.menu.checks.BanwaveMenu;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class BanwaveCommand extends SubCommand {

    public BanwaveCommand(OculusAI plugin) {
        super(plugin, "banwave", List.of("bw"), "oculusai.admin",
                "banwave [run|on|off|clear]",
                "Manage Banwave mode and queue",
                false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        if (args.length == 0) {
            if (sender instanceof Player player) {
                new BanwaveMenu(plugin, player).open();
                return;
            }
            boolean on = plugin.punishments().isBanwaveEnabled();
            int size = plugin.punishments().banwaveQueue().size();
            reply(sender, ru
                    ? "<white>Banwave: " + (on ? "<green>Вкл" : "<gray>Выкл") + " <dark_gray>| <gray>в очереди: <white>" + size
                    : "<white>Banwave: " + (on ? "<green>On" : "<gray>Off") + " <dark_gray>| <gray>queued: <white>" + size);
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "run", "execute", "start" -> {
                int count = plugin.punishments().runBanwave(sender.getName());
                if (count == 0) {
                    reply(sender, ru ? "<gray>Очередь Banwave пуста." : "<gray>Banwave queue is empty.");
                }
            }
            case "on", "enable" -> {
                plugin.getConfig().set("punishment.banwave.enabled", true);
                plugin.saveConfig();
                reply(sender, ru ? "<green>Режим Banwave включён." : "<green>Banwave mode enabled.");
            }
            case "off", "disable" -> {
                plugin.getConfig().set("punishment.banwave.enabled", false);
                plugin.saveConfig();
                reply(sender, ru ? "<yellow>Режим Banwave выключен." : "<yellow>Banwave mode disabled.");
            }
            case "clear" -> {
                int cleared = plugin.punishments().clearBanwave();
                reply(sender, ru
                        ? "<gray>Очередь Banwave очищена (<white>" + cleared + "<gray>)."
                        : "<gray>Cleared Banwave queue (<white>" + cleared + "<gray>).");
            }
            case "remove" -> {
                if (args.length < 2) {
                    reply(sender, "<gray>Usage: /ai banwave remove <player>");
                    return;
                }
                String target = args[1];
                boolean removed = false;
                for (Punishments.BanwaveEntry entry : plugin.punishments().banwaveQueue()) {
                    if (entry.name().equalsIgnoreCase(target)) {
                        removed = plugin.punishments().removeFromBanwave(entry.uuid());
                        break;
                    }
                }
                reply(sender, removed
                        ? (ru ? "<gray>Игрок <white>" + target + " <gray>убран из очереди." : "<gray>Removed <white>" + target + " <gray>from queue.")
                        : (ru ? "<red>Игрок не найден в очереди." : "<red>Player not found in queue."));
            }
            default -> reply(sender, "<gray>Usage: /ai banwave [run|on|off|clear|remove <player>]");
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("run", "on", "off", "clear", "remove");
        }
        if (args.length == 2 && "remove".equalsIgnoreCase(args[0])) {
            return plugin.punishments().banwaveQueue().stream().map(Punishments.BanwaveEntry::name).toList();
        }
        return List.of();
    }
}
