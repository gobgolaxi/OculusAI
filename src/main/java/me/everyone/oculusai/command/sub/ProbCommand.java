package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class ProbCommand extends SubCommand {

    public ProbCommand(OculusAI plugin) {
        super(plugin, "prob", List.of("watch", "p"), "oculusai.alerts",
                "/ai prob [nick]",
                "Toggle live model readings for a player or disable all.", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player watcher = (Player) sender;

        if (args.length == 0 || args[0].equalsIgnoreCase("off")) {
            plugin.displays().stop(watcher);
            replyKey(sender, "prob.stopped-all");
            return;
        }

        PlayerData target = plugin.data().byName(args[0]);
        if (target == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }

        boolean started = plugin.displays().toggleWatch(watcher, target);
        replyKey(sender, started ? "prob.started" : "prob.stopped-target",
                Map.of("player", target.name()));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        return onlineNames(args[0]);
    }
}
