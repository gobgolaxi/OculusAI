package me.everyone.oculusai.command.sub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.core.Msg;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Shows the last probability produced by the crystal model. */
public final class CrystalProbCommand extends SubCommand {

    public CrystalProbCommand(OculusAI plugin) {
        super(plugin, "probcrystal", List.of("crystalprob"), "oculusai.alerts",
                "/oai probcrystal <player|off>",
                "Show a player's crystal model reading.", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player watcher = (Player) sender;
        if (args.length == 0 || args[0].equalsIgnoreCase("off")
                || args[0].equalsIgnoreCase("stop")) {
            plugin.displays().stop(watcher);
            return;
        }

        PlayerData target = plugin.data().byName(args[0]);
        if (target == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }

        double probability = target.crystal().probability();
        String value = Double.isNaN(probability) ? "-" : Msg.probability(probability);
        reply(sender, "<white>Crystal probability <accent>" + value
                + "<white> | buffer <accent>" + Msg.round(target.crystal().buffer(), 1)
                + "<white> | <accent>" + target.name());
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        List<String> options = new ArrayList<>(onlineNames(args[0]));
        if ("off".startsWith(args[0].toLowerCase(Locale.ROOT))) {
            options.add("off");
        }
        return options;
    }
}
