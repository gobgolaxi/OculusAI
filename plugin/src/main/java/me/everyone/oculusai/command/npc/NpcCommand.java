package me.everyone.oculusai.command.npc;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.ui.menu.tools.DummyMenu;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class NpcCommand extends SubCommand {

    public NpcCommand(OculusAI plugin) {
        super(plugin, "npc", List.of("dummy", "sparring"), "oculusai.npc",
                "/ai npc [menu|stop|move|tp|clear|still|mortal|noattack|nojump|nokb|hp:N|dist:N|speed:N]",
                "Spawn, configure, or clear sparring NPCs.", false);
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

        if (args.length > startIdx) {
            String action = args[startIdx].toLowerCase(Locale.ROOT);
            if (action.equals("clear") || action.equals("off") || action.equals("remove")) {
                plugin.npcs().clearOwned(target.getUniqueId());
                if (target.equals(sender)) {
                    replyKey(sender, "npc.cleared");
                } else {
                    reply(sender, "<white>NPC для <accent>" + target.getName() + "<white> убраны.");
                }
                return;
            }
            if (action.equals("menu") || action.equals("edit") || action.equals("gui") || action.equals("settings")) {
                if (!(sender instanceof Player viewer)) {
                    reply(sender, "<white>Меню настроек NPC можно открыть только из игры.");
                    return;
                }
                UUID dummyId = plugin.npcs().firstOwned(target.getUniqueId());
                if (dummyId == null) {
                    int spawned = plugin.testServer().spawnDummies(target, 1, NpcOptions.DEFAULT);
                    if (spawned == 0) {
                        replyKey(sender, plugin.npcs().supported() ? "npc.full" : "npc.unsupported");
                        return;
                    }
                    dummyId = plugin.npcs().firstOwned(target.getUniqueId());
                }
                if (dummyId != null) {
                    new DummyMenu(plugin, viewer, dummyId).open();
                }
                return;
            }
            if (action.equals("stop") || action.equals("freeze")) {
                int count = plugin.npcs().setOwnedStationary(target.getUniqueId(), true);
                if (count == 0) {
                    reply(sender, "<white>У тебя нет активных NPC. Создай через <accent>/ai npc<white>.");
                } else {
                    reply(sender, "<white>NPC остановлен на месте (<accent>/ai npc move<white> чтобы запустить).");
                }
                return;
            }
            if (action.equals("move") || action.equals("start") || action.equals("unfreeze") || action.equals("go")) {
                int count = plugin.npcs().setOwnedStationary(target.getUniqueId(), false);
                if (count == 0) {
                    reply(sender, "<white>У тебя нет активных NPC. Создай через <accent>/ai npc<white>.");
                } else {
                    reply(sender, "<white>NPC снова двигается.");
                }
                return;
            }
            if (action.equals("tp") || action.equals("here")) {
                Location front = target.getLocation().clone()
                        .add(target.getLocation().getDirection().setY(0).normalize().multiply(2.0D));
                int count = plugin.npcs().teleportOwned(target.getUniqueId(), front);
                if (count == 0) {
                    reply(sender, "<white>У тебя нет активных NPC в этом мире.");
                } else {
                    reply(sender, "<white>NPC телепортирован к тебе.");
                }
                return;
            }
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
        double distance = NpcOptions.DEFAULT_DISTANCE;
        double speed = NpcOptions.DEFAULT_SPEED;
        boolean attacking = true;
        boolean jumping = true;
        boolean knockback = true;

        for (int i = startIdx; i < args.length; i++) {
            String arg = args[i];
            String lower = arg.toLowerCase(Locale.ROOT);
            if (lower.equals("clear") || lower.equals("off")) {
                plugin.npcs().clearOwned(target.getUniqueId());
                reply(sender, "<white>NPC для <accent>" + target.getName() + "<white> убраны.");
                return;
            }
            if (lower.startsWith("hp:")) {
                try {
                    health = Double.parseDouble(arg.substring(3));
                } catch (NumberFormatException ignored) {
                    replyKey(sender, "npc.usage", Map.of("value", usageText()));
                    return;
                }
                continue;
            }
            if (lower.startsWith("dist:") || lower.startsWith("distance:")) {
                try {
                    String raw = lower.startsWith("dist:") ? arg.substring(5) : arg.substring(9);
                    distance = NpcOptions.clampDistance(Double.parseDouble(raw));
                } catch (NumberFormatException ignored) {
                    replyKey(sender, "npc.usage", Map.of("value", usageText()));
                    return;
                }
                continue;
            }
            if (lower.startsWith("speed:")) {
                try {
                    speed = NpcOptions.clampSpeed(Double.parseDouble(arg.substring(6)));
                } catch (NumberFormatException ignored) {
                    replyKey(sender, "npc.usage", Map.of("value", usageText()));
                    return;
                }
                continue;
            }
            if (lower.equals("still") || lower.equals("stationary")) {
                stationary = true;
                continue;
            }
            if (lower.equals("mortal") || lower.equals("vulnerable")) {
                invulnerable = false;
                continue;
            }
            if (lower.equals("noattack") || lower.equals("passive")) {
                attacking = false;
                continue;
            }
            if (lower.equals("nojump")) {
                jumping = false;
                continue;
            }
            if (lower.equals("nokb") || lower.equals("noknockback")) {
                knockback = false;
                continue;
            }
            try {
                requested = Integer.parseInt(arg);
            } catch (NumberFormatException ignored) {
                replyKey(sender, "npc.usage", Map.of("value", usageText()));
                return;
            }
        }

        NpcOptions options = new NpcOptions(health, stationary, invulnerable, distance, speed, attacking, jumping, knockback);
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
        List<String> keywords = List.of(
                "menu", "stop", "move", "tp", "clear",
                "still", "mortal", "noattack", "nojump", "nokb",
                "dist:2.0", "speed:1.0", "hp:20");
        if (args.length == 1) {
            List<String> opts = new ArrayList<>(onlineNames(args[0]));
            for (String kw : keywords) {
                if (kw.startsWith(args[0].toLowerCase(Locale.ROOT))) {
                    opts.add(kw);
                }
            }
            return opts;
        }
        if (args.length >= 2) {
            String last = args[args.length - 1].toLowerCase(Locale.ROOT);
            List<String> opts = new ArrayList<>();
            for (String kw : keywords) {
                if (kw.startsWith(last)) {
                    opts.add(kw);
                }
            }
            return opts;
        }
        return List.of();
    }
}
