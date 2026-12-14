package me.everyone.oculusai.command.sub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class NpcCommand extends SubCommand {

    public NpcCommand(OculusAI plugin) {
        super(plugin, "npc", List.of("dummy", "sparring"), "oculusai.npc",
                "/ai npc [игрок] [clear|still|mortal|hp:N]",
                "Spawn or clear sparring NPCs for yourself or a player.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player target = sender instanceof Player p ? p : null;
        int startIdx = 0;

        if (args.length > 0) {
            PlayerData named = plugin.data().byName(args[0]);
            if (named != null && named.player() != null && named.player().isOnline()) {
                target = named.player();
                startIdx = 1;
            }
        }

        if (target == null) {
            reply(sender, "<white>Укажите онлайн-игрока: <accent>/ai npc &lt;ник&gt;");
            return;
        }

        if (args.length > startIdx && (args[startIdx].equalsIgnoreCase("clear") || args[startIdx].equalsIgnoreCase("off"))) {
            plugin.npcs().clearOwned(target.getUniqueId());
            if (target.equals(sender)) {
                replyKey(sender, "npc.cleared");
            } else {
                reply(sender, "<white>NPC для <accent>" + target.getName() + "<white> убраны.");
            }
            return;
        }

        if (args.length == startIdx && plugin.npcs().hasOwned(target.getUniqueId())) {
            plugin.npcs().clearOwned(target.getUniqueId());
            if (target.equals(sender)) {
                replyKey(sender, "npc.cleared");
            } else {
                reply(sender, "<white>NPC для <accent>" + target.getName() + "<white> убраны.");
            }
            return;
        }

        int requested = 1;
        double health = -1.0D;
        boolean stationary = false;
        boolean invulnerable = true;

        for (int i = startIdx; i < args.length; i++) {
            String arg = args[i];
            if (arg.equalsIgnoreCase("clear") || arg.equalsIgnoreCase("off")) {
                plugin.npcs().clearOwned(target.getUniqueId());
                reply(sender, "<white>NPC для <accent>" + target.getName() + "<white> убраны.");
                return;
            }
            if (arg.toLowerCase(Locale.ROOT).startsWith("hp:")) {
                try {
                    health = Double.parseDouble(arg.substring(3));
                } catch (NumberFormatException ignored) {
                    replyKey(sender, "npc.usage", Map.of("value", usageText()));
                    return;
                }
                continue;
            }
            if (arg.equalsIgnoreCase("still") || arg.equalsIgnoreCase("stationary")) {
                stationary = true;
                continue;
            }
            if (arg.equalsIgnoreCase("mortal") || arg.equalsIgnoreCase("vulnerable")) {
                invulnerable = false;
                continue;
            }
            try {
                requested = Integer.parseInt(arg);
            } catch (NumberFormatException ignored) {
                replyKey(sender, "npc.usage", Map.of("value", usageText()));
                return;
            }
        }

        NpcOptions options = new NpcOptions(health, stationary, invulnerable);
        int spawned = plugin.testServer().spawnDummies(target, requested, options);
        if (spawned == 0) {
            replyKey(sender, plugin.npcs().supported() ? "npc.full" : "npc.unsupported");
            return;
        }
        if (target.equals(sender)) {
            replyKey(sender, "npc.spawned", Map.of("value", Integer.toString(spawned)));
        } else {
            reply(sender, "<white>Заспавнено NPC для <accent>" + target.getName() + "<white>: <accent>" + spawned);
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            List<String> opts = new ArrayList<>(onlineNames(args[0]));
            for (String kw : List.of("clear", "still", "mortal")) {
                if (kw.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    opts.add(kw);
                }
            }
            return opts;
        }
        if (args.length == 2) {
            List<String> opts = new ArrayList<>();
            for (String kw : List.of("clear", "still", "mortal")) {
                if (kw.startsWith(args[1].toLowerCase(Locale.ROOT))) {
                    opts.add(kw);
                }
            }
            return opts;
        }
        return List.of();
    }
}
