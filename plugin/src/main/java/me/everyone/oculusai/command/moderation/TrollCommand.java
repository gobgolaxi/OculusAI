package me.everyone.oculusai.command.moderation;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.ui.menu.checks.MitigationMenu;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class TrollCommand extends SubCommand {

    public TrollCommand(OculusAI plugin) {
        super(plugin, "troll", List.of("mitigation"), "oculusai.admin",
                "troll",
                "Open Troll & Mitigation settings menu",
                true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (sender instanceof Player player) {
            new MitigationMenu(plugin, player).open();
        }
    }
}
