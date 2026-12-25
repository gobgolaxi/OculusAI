package me.everyone.oculusai.command.general;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class MenuCommand extends SubCommand {
    public MenuCommand(OculusAI plugin) {
        super(plugin, "menu", List.of(), "oculusai.menu",
                "/oai menu [dashboard|checks|punishments|settings|sessions]",
                "Open a menu.", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        String menu = args.length == 0 ? "dashboard" : args[0].toLowerCase(Locale.ROOT);
        switch (menu) {
            case "dashboard", "main" -> plugin.menus().openDashboard(player);
            case "punishments", "punish" -> plugin.menus().openPunishments(player);
            case "checks" -> plugin.menus().openChecks(player);
            case "settings" -> plugin.menus().openSettings(player);
            case "sessions" -> plugin.menus().openSessions(player);
            default -> reply(sender, "<white>Unknown menu. Use <accent>dashboard, checks, punishments, settings<white> or <accent>sessions<white>.");
        }
    }
}
