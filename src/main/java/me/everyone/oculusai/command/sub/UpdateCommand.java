package me.everyone.oculusai.command.sub;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;

public final class UpdateCommand extends SubCommand {

    public UpdateCommand(OculusAI plugin) {
        super(plugin, "update", List.of("version", "ver"), "oculusai.command",
                "/oai update", "Check for a newer build of the anticheat.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!plugin.config().updateEnabled()) {
            replyKey(sender, "update.disabled");
            return;
        }
        plugin.updates().checkNow(sender);
    }
}
