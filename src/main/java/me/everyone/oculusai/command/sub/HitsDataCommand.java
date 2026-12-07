package me.everyone.oculusai.command.sub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.util.player.PlayerData;
import me.everyone.oculusai.util.storage.HitsDataset;
import org.bukkit.command.CommandSender;

public final class HitsDataCommand extends SubCommand {

    private static final List<String> ACTIONS = List.of("add", "rem", "collect", "stop", "list");

    public HitsDataCommand(OculusAI plugin) {
        super(plugin, "datatrigger", List.of("triggerdata", "datahits"), "oculusai.data",
                "/ai ml trigger add|rem|collect|stop|list",
                "Record the Oculus Trigger (v10) TriggerBot / sprint-reset dataset.", false);
    }

    private HitsDataset dataset() {
        return plugin.hitsData();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> add(sender, args);
            case "rem", "remove" -> remove(sender, args);
            case "collect", "start" -> start(sender);
            case "stop" -> stop(sender);
            case "list" -> list(sender);
            default -> reply(sender, "<white>Trigger usage: <accent>/ai ml trigger add cheater|legit <player> | rem <player> | collect | stop | list");
        }
    }

    private void add(CommandSender sender, String[] args) {
        if (args.length < 3) {
            reply(sender, "<white>Usage: <accent>/ai ml hits add cheater|legit <player>");
            return;
        }
        String rawLabel = args[1].toLowerCase(Locale.ROOT);
        String label = switch (rawLabel) {
            case "legit" -> "legit";
            case "cheat", "cheater" -> "cheater";
            default -> null;
        };
        if (label == null) {
            reply(sender, "<white>Usage: <accent>/ai ml hits add cheater|legit <player>");
            return;
        }
        PlayerData data = plugin.data().byName(args[2]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        dataset().enrol(data, label);
        reply(sender, "<white>[Trigger] Signed up <accent>" + data.name() + "<white> as <accent>" + label
                + "<white>." + (dataset().collecting()
                ? " <white>Recording already running."
                : " <white>Start with <accent>/ai ml trigger collect<white>."));
    }

    private void remove(CommandSender sender, String[] args) {
        HitsDataset.Entry entry = args.length < 2 ? null : dataset().byName(args[1]);
        if (entry == null) {
            reply(sender, "<white>[Hits] Nobody called <accent>" + (args.length < 2 ? "?" : args[1]) + "<white> is on the roster.");
            return;
        }
        dataset().unenrol(entry.uuid());
        reply(sender, "<white>[Hits] Removed <accent>" + entry.name() + "<white> from the roster.");
    }

    private void start(CommandSender sender) {
        if (dataset().roster().isEmpty()) {
            reply(sender, "<white>[Hits] Nobody is signed up. <accent>/ai ml hits add cheater|legit <player>");
            return;
        }
        int started = dataset().start();
        reply(sender, "<white>[Trigger] Recording <accent>" + started
                + "<white> player(s) (schema v10, hits + sprint-reset + miss-swings). <accent>/ai ml trigger stop<white> saves everything.");
    }

    private void stop(CommandSender sender) {
        if (!dataset().serviceAccepts()) {
            reply(sender, "<white>[Hits] Service does not accept schema v10 yet.");
            return;
        }
        Map<String, CompletableFuture<Integer>> results = dataset().stop();
        if (results.isEmpty()) {
            reply(sender, "<white>[Hits] Stopped. Nothing captured yet.");
            return;
        }
        reply(sender, "<white>[Hits] Stopped, sending <accent>" + results.size() + "<white> session(s)...");
        results.forEach((name, future) -> future.thenAccept(stored -> plugin.mainThread().run(() ->
                reply(sender, stored == null
                        ? "<white>[Hits] <accent>" + name + "<white>: upload failed (queued for retry)."
                        : "<white>[Hits] <accent>" + name + "<white>: <accent>" + stored + "<white> windows saved."))));
    }

    private void list(CommandSender sender) {
        if (dataset().roster().isEmpty()) {
            reply(sender, "<white>[Hits] Roster is empty.");
            return;
        }
        reply(sender, dataset().collecting()
                ? "<white>[Hits] Recording active:"
                : "<white>[Hits] Roster (idle):");
        for (HitsDataset.Entry entry : dataset().roster()) {
            int recorded = dataset().recorded(entry.uuid());
            reply(sender, "<gray>- <white>" + entry.name()
                    + " <dark_gray>[<accent>" + entry.label() + "<dark_gray>] "
                    + "<white>" + (recorded < 0 ? "offline" : recorded + " windows"));
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return filter(ACTIONS, args[0]);
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        if (action.equals("add")) {
            if (args.length == 2) {
                return filter(List.of("cheater", "legit"), args[1]);
            }
            if (args.length == 3) {
                return onlineNames(args[2]);
            }
        }
        if ((action.equals("rem") || action.equals("remove")) && args.length == 2) {
            List<String> names = new ArrayList<>();
            for (HitsDataset.Entry entry : dataset().roster()) {
                names.add(entry.name());
            }
            return filter(names, args[1]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String typed) {
        String lower = typed.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(option);
            }
        }
        return out;
    }
}
