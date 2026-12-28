package me.everyone.oculusai.command.moderation;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class PunishCommand extends SubCommand {

    private final boolean ban;

    private PunishCommand(OculusAI plugin, String name, List<String> aliases, boolean ban,
                          String description) {
        super(plugin, name, aliases, "oculusai.punish",
                "/oai " + name + " <player> [reason]", description, false);
        this.ban = ban;
    }

    public static PunishCommand kick(OculusAI plugin) {
        return new PunishCommand(plugin, "kick", List.of(), false,
                "Kick a player with the anticheat's send-off.");
    }

    public static PunishCommand ban(OculusAI plugin) {
        return new PunishCommand(plugin, "ban", List.of(), true,
                "Ban a player with the anticheat's send-off.");
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            replyKey(sender, "manual.usage", Map.of("value", usageText()));
            return;
        }

        Player target = plugin.getServer().getPlayerExact(args[0]);
        if (target == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        if (sender instanceof Player player && player.getUniqueId().equals(target.getUniqueId())) {
            replyKey(sender, "manual.self");
            return;
        }

        String reason = args.length > 1
                ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim()
                : plugin.config().punishmentKickMessage();

        if (!plugin.punishments().manual(target, ban, reason, sender.getName())) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        replyKey(sender, ban ? "manual.banned" : "manual.kicked", Map.of(
                "player", target.getName(),
                "reason", reason));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? onlineNames(args[0]) : List.of();
    }
}
