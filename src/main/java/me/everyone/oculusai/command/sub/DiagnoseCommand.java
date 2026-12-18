package me.everyone.oculusai.command.sub;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.detection.AimTiming;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class DiagnoseCommand extends SubCommand {

    public DiagnoseCommand(OculusAI plugin) {
        super(plugin, "diagnose", List.of(), "oculusai.alerts",
                "/ai diagnose <nick>", "Show why Aim is or is not analysing a player.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 1) {
            sender.sendMessage(usage());
            return;
        }
        Player target = plugin.getServer().getOnlinePlayers().stream()
                .filter(player -> player.getName().equalsIgnoreCase(args[0]))
                .findFirst().orElse(null);
        if (target == null) {
            sender.sendMessage("Aim: player absent from server online list ("
                    + plugin.getServer().getOnlinePlayers().size() + " online).");
            return;
        }
        plugin.platform().onEntity(target, () -> show(sender, target));
    }

    private void show(CommandSender sender, Player target) {
        var config = plugin.config();
        var api = plugin.api();
        var data = plugin.data().get(target);
        sender.sendMessage("Aim " + target.getName() + " | plugin=" + plugin.getDescription().getVersion()
                + " | online=" + target.isOnline() + " | tracked=" + (data != null));
        sender.sendMessage("Analysis=" + config.analysisEnabled() + " | Aim check=" + config.checkAimEnabled()
                + " | bypass=" + plugin.bypass().isBypassed(target) + " | excluded=" + api.excluded(target));
        int status = api.lastAimHttpStatus();
        int required = api.predictWindowTicks(config.windowTicks());
        sender.sendMessage("API ready=" + api.reachable() + " | model=" + api.activeModelChoice()
                + " | window=" + required + " | last server-wide Aim HTTP=" + (status == 0 ? "-" : status));
        if (data == null) {
            return;
        }
        sender.sendMessage("Combat=" + data.inCombat(config.combatMs()) + " | samples=" + data.aimSampleCount()
                + "/" + required + " | stale=" + data.aimSamplesStale(AimTiming.STALE_MS)
                + " | analysed=" + data.windowsAnalysed());
        var last = data.aimDiagnostic();
        if (last != null) {
            sender.sendMessage("Last Aim stage: " + last.stage() + " ("
                    + Math.max(0, (System.currentTimeMillis() - last.at()) / 1000) + "s ago)");
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? onlineNames(args[0]) : List.of();
    }
}
