package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/** Entry point for all interactive menus. */
public final class MenuCommand extends SubCommand {
    public MenuCommand(OculusAI plugin) {
        super(plugin, "menu", List.of(), "oculusai.command",
                "/oai menu [dashboard|journal|checks|settings|sessions]",
                "Open a menu.", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        String menu = args.length == 0 ? "dashboard" : args[0].toLowerCase(Locale.ROOT);
        switch (menu) {
            case "dashboard", "main" -> plugin.menus().openDashboard(player);
            case "journal" -> plugin.menus().openJournal(player);
            case "checks" -> plugin.menus().openChecks(player);
            case "settings" -> plugin.menus().openSettings(player);
            case "sessions" -> plugin.menus().openSessions(player);
            default -> reply(sender, "<white>Unknown menu. Use <accent>dashboard, journal, checks, settings<white> or <accent>sessions<white>.");
        }
    }
}
