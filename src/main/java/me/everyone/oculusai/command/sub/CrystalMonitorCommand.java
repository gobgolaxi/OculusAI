package me.everyone.oculusai.command.sub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;

/** Continuously prints the latest crystal-model reading. */
public final class CrystalMonitorCommand extends SubCommand {

    public CrystalMonitorCommand(OculusAI plugin) {
        super(plugin, "monitorcrystal", List.of("crystalmonitor"), "oculusai.alerts",
                "/oai monitorcrystal [stop|player...]",
                "Watch crystal model readings.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            plugin.monitors().toggleCrystal(sender);
            return;
        }
        String first = args[0].toLowerCase(Locale.ROOT);
        if (first.equals("stop") || first.equals("off") || first.equals("clear")) {
            plugin.monitors().stop(sender);
            return;
        }
        plugin.monitors().startCrystal(sender, List.of(args));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> options = new ArrayList<>(plugin.monitors().onlineNames(args[0]));
            for (String option : List.of("stop", "off")) {
                if (option.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    options.add(option);
                }
            }
            return options;
        }
        return plugin.monitors().onlineNames(args[args.length - 1]);
    }
}
