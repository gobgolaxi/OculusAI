package me.everyone.oculusai.command.moderation;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.check.Alerts.VerboseScope;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class VerboseCommand extends SubCommand {

    private static final String USAGE = "/ai verbose [all|movement|elytra [player]|off]";
    private static final List<String> MODES = List.of("all", "movement", "elytra", "off");

    public VerboseCommand(OculusAI plugin) {
        super(plugin, "verbose", List.of("v"), "oculusai.alerts",
                USAGE, "Toggle detailed real-time verbose alerts", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player viewer = (Player) sender;
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        String mode = args.length == 0 ? "all" : args[0].toLowerCase(Locale.ROOT);
        if (args.length > 2 || !MODES.contains(mode) || (mode.equals("off") && args.length == 2)) {
            reply(sender, "<white>" + USAGE);
            return;
        }
        if (mode.equals("off")) {
            plugin.alerts().stopVerbose(viewer.getUniqueId());
            reply(sender, ru ? "<white>Verbose выключен." : "<white>Verbose disabled.");
            return;
        }

        Player target = args.length == 2 ? plugin.getServer().getPlayerExact(args[1]) : null;
        if (args.length == 2 && target == null) {
            reply(sender, ru ? "<red>Игрок не в сети." : "<red>Player is not online.");
            return;
        }
        VerboseScope scope = VerboseScope.valueOf(mode.toUpperCase(Locale.ROOT));
        boolean enabled = plugin.alerts().toggleVerbose(viewer.getUniqueId(), scope,
                target == null ? null : target.getUniqueId());
        String status = enabled ? (ru ? "включён" : "enabled") : (ru ? "выключен" : "disabled");
        reply(sender, "<white>Verbose " + status + " <gray>(" + mode
                + (target == null ? "" : ": " + target.getName()) + ").");
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return MODES.stream().filter(mode -> mode.startsWith(prefix)).toList();
        }
        if (args.length == 2) {
            String mode = args[0].toLowerCase(Locale.ROOT);
            if (MODES.contains(mode) && !mode.equals("off")) {
                return onlineNames(args[1]);
            }
        }
        return List.of();
    }
}
