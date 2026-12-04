package me.everyone.oculusai.command.sub;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;

public final class MathCommand extends SubCommand {

    public MathCommand(OculusAI plugin) {
        super(plugin, "math", List.of("buffer"), "oculusai.command",
                "/oai math", "Show the raw model probability instead of the smoothed one.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        boolean math = plugin.detection().toggleMath();
        sender.sendMessage(plugin.config().prefix() + plugin.lang().textOr(
                math ? "math.enabled" : "math.disabled",
                math ? "<white>Prob shows the smoothed reading. The buffer, "
                        + "Aim alerts and punishments work as usual."
                     : "<white>Prob shows the raw model probability. The buffer "
                        + "and checks keep running."));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return List.of();
    }
}
