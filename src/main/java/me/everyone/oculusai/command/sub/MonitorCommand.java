package me.everyone.oculusai.command.sub;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;

public final class MonitorCommand extends SubCommand {

    public MonitorCommand(OculusAI plugin) {
        super(plugin, "monitor", List.of("mon", "watch"), "oculusai.alerts",
                "/ai monitor",
                "Toggle live Aim and Crystal readings.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length != 0) {
            reply(sender, "<accent>/ai monitor");
            return;
        }
        replyKey(sender, plugin.monitors().toggleGlobal(sender)
                ? "monitor-cmd.feed-on" : "monitor-cmd.feed-off");
    }
}
