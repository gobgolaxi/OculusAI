package me.everyone.oculusai.command.moderation;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class AlertToggleCommand extends SubCommand {
    private final boolean joins;

    public AlertToggleCommand(OculusAI plugin, boolean joins) {
        super(plugin, joins ? "joinedplayersalerts" : "alerts", List.of(), "oculusai.alerts",
                joins ? "/ai joinedplayersalerts" : "/ai alerts", "Toggle personal notifications.", true);
        this.joins = joins;
    }

    @Override public void execute(CommandSender sender, String[] args) {
        if (args.length != 0) {
            reply(sender, "<gray>" + usage());
            return;
        }
        boolean enabled = plugin.alerts().toggleAlerts(((Player) sender).getUniqueId(), joins);
        reply(sender, "<gray>" + (joins ? "Сообщения о входе" : "Алерты")
                + (enabled ? " <green>включены" : " <red>выключены"));
    }
}
