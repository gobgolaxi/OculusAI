package me.everyone.oculusai.command.sub;

import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class VerboseCommand extends SubCommand {

    public VerboseCommand(OculusAI plugin) {
        super(plugin, "verbose", List.of("v"), "oculusai.alerts",
                "/ai verbose [elytra] [player]", "Toggle detailed real-time verbose alerts", true);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        boolean elytra = args.length > 0 && args[0].equalsIgnoreCase("elytra");
        int targetIndex = elytra ? 1 : 0;
        if (args.length > targetIndex + 1) {
            reply(player, "<white>/ai verbose [elytra] [player]");
            return;
        }
        Player target = args.length > targetIndex
                ? plugin.getServer().getPlayerExact(args[targetIndex]) : null;
        if (args.length > targetIndex && target == null) {
            replyKey(player, "shared.player-offline");
            return;
        }
        boolean enabled = plugin.alerts().toggleVerbose(player.getUniqueId(),
                target == null ? null : target.getUniqueId(), elytra);
        String mode = elytra ? (ru ? "Дебаг элитр" : "Elytra debug") : "Verbose";
        String who = target == null ? "" : " <gray>@<white>" + target.getName();
        reply(player, "<white>" + mode + who + " "
                + (enabled ? (ru ? "<green>вкл." : "<green>on") : (ru ? "<red>выкл." : "<red>off")));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("elytra")) return onlineNames(args[1]);
        if (args.length != 1) return List.of();
        var suggestions = new java.util.ArrayList<>(onlineNames(args[0]));
        if ("elytra".startsWith(args[0].toLowerCase(java.util.Locale.ROOT))) suggestions.add("elytra");
        return suggestions;
    }
}
