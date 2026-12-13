package me.everyone.oculusai.command.sub;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class VerboseCommand extends SubCommand {

    public VerboseCommand(OculusAI plugin) {
        super(plugin, "verbose", List.of("v"), "oculusai.alerts",
                "/ai verbose", "Toggle detailed real-time verbose alerts", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 0) {
            reply(sender, "<white>/ai verbose");
            return;
        }
        Player player = (Player) sender;
        boolean enabled = plugin.alerts().toggleVerbose(player.getUniqueId());
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        String msg = enabled
                ? (ru ? "<white>Verbose-алерты <green>включены<gray> (все флаги в реальном времени)."
                      : "<white>Verbose alerts <green>enabled<gray> (real-time flags, no cooldown).")
                : (ru ? "<white>Verbose-алерты <red>выключены<gray>."
                      : "<white>Verbose alerts <red>disabled<gray>.");
        reply(player, msg);
    }
}
