package me.everyone.oculusai.command.sub;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class VerboseCommand extends SubCommand {

    public VerboseCommand(OculusAI plugin) {
        super(plugin, "verbose", List.of("v"), "oculusai.alerts",
                "/ai verbose [elytra]", "Toggle detailed real-time verbose alerts", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        if (args.length == 1 && args[0].equalsIgnoreCase("elytra")) {
            boolean enabled = plugin.alerts().toggleElytraVerbose(player.getUniqueId());
            reply(player, enabled
                    ? (ru ? "<green>Дебаг элитр включён." : "<green>Elytra debug enabled.")
                    : (ru ? "<red>Дебаг элитр выключен." : "<red>Elytra debug disabled."));
            return;
        }
        if (args.length > 0) {
            reply(player, "<white>/ai verbose [elytra]");
            return;
        }
        boolean enabled = plugin.alerts().toggleVerbose(player.getUniqueId());
        String msg = enabled
                ? (ru ? "<white>Verbose-алерты <green>включены<gray> (все флаги в реальном времени)."
                      : "<white>Verbose alerts <green>enabled<gray> (real-time flags, no cooldown).")
                : (ru ? "<white>Verbose-алерты <red>выключены<gray>."
                      : "<white>Verbose alerts <red>disabled<gray>.");
        reply(player, msg);
    }
    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 && "elytra".startsWith(args[0].toLowerCase(java.util.Locale.ROOT))
                ? List.of("elytra") : List.of();
    }
}
