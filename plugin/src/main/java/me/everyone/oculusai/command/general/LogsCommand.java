package me.everyone.oculusai.command.general;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class LogsCommand extends SubCommand {
    public LogsCommand(OculusAI plugin) {
        super(plugin, "logs", List.of(), "oculusai.logs",
                "/ai logs", "View API timeouts, recovery and plugin diagnostics.", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        plugin.openErrorLogs((Player) sender);
    }
}
