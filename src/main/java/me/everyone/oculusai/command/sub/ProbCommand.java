package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.core.Msg;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class ProbCommand extends SubCommand {

    public ProbCommand(OculusAI plugin) {
        super(plugin, "prob", List.of("watch", "p"), "oculusai.alerts",
                "/oai prob <default|crystal|both> <player>",
                "Show a player's model readings.", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player watcher = (Player) sender;

        if (args.length == 1 && args[0].equalsIgnoreCase("off")) {
            plugin.displays().stop(watcher);
            return;
        }

        if (args.length != 2 || !isMode(args[0])) {
            reply(sender, "<white>Использование: <accent>/ai prob default|crystal|both <ник>");
            return;
        }

        String mode = args[0].toLowerCase(Locale.ROOT);

        PlayerData target = plugin.data().byName(args[1]);
        if (target == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }

        if (mode.equals("default") || mode.equals("both")) {
            plugin.displays().watch(watcher, target);
            replyKey(sender, "prob.watching", Map.of(
                    "player", target.name(),
                    "buffer", Msg.round(target.buffer(), 1),
                    "probability", Msg.probability(shownProbability(target)),
                    "windows", Integer.toString(target.windowsAnalysed())));
        }
        if (mode.equals("crystal") || mode.equals("both")) {
            double crystal = target.crystal().probability();
            reply(sender, "<white>Crystal probability: <accent>"
                    + (Double.isNaN(crystal) ? "-" : Msg.probability(crystal))
                    + "<white> | buffer <accent>" + Msg.round(target.crystal().buffer(), 1)
                    + "<white> | <accent>" + target.name());
        }
        if (mode.equals("default") && target.windowsAnalysed() == 0) {
            replyKey(sender, "prob.no-data");
        }
    }

    /** The model's raw answer when /oai math is off, the smoothed one that
     *  feeds the buffer otherwise. The buffer number is unaffected. */
    private double shownProbability(PlayerData target) {
        return target.displayProbability(!plugin.detection().mathEnabled());
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> modes = new java.util.ArrayList<>();
            for (String mode : List.of("default", "crystal", "both", "off")) {
                if (mode.startsWith(args[0].toLowerCase(Locale.ROOT))) modes.add(mode);
            }
            return modes;
        }
        if (args.length != 2 || !isMode(args[0])) {
            return List.of();
        }
        return onlineNames(args[1]);
    }

    private static boolean isMode(String value) {
        return value.equalsIgnoreCase("default") || value.equalsIgnoreCase("crystal")
                || value.equalsIgnoreCase("both");
    }
}
