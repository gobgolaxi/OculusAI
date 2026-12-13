package me.everyone.oculusai.command.sub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.util.player.PlayerData;
import me.everyone.oculusai.util.storage.SentinelDataset;
import org.bukkit.command.CommandSender;

public final class SentinelDataCommand extends SubCommand {

    private static final List<String> ACTIONS = List.of("add", "rem", "collect", "stop", "list");

    public SentinelDataCommand(OculusAI plugin) {
        super(plugin, "datasentinel", List.of("sentineldata"), "oculusai.data",
                "/ai ml sentinel add|rem|collect|stop|list",
                "Record the Oculus Sentinel (v9) meta-classifier dataset.", false);
    }

    private SentinelDataset dataset() {
        return plugin.sentinelData();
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
            default -> reply(sender, "<white>Sentinel usage: <accent>/ai ml data add cheater|legit <player> | rem <player> | collect | stop | list");
        }
    }

    private void add(CommandSender sender, String[] args) {
        if (args.length < 3) {
            reply(sender, "<white>Usage: <accent>/ai ml data add cheater|legit <player>");
            return;
        }
        String rawLabel = args[1].toLowerCase(Locale.ROOT);
        String label = switch (rawLabel) {
            case "legit" -> "legit";
            case "cheat", "cheater" -> "cheater";
            default -> null;
        };
        if (label == null) {
            reply(sender, "<white>Usage: <accent>/ai ml data add cheater|legit <player>");
            return;
        }
        PlayerData data = plugin.data().byName(args[2]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        dataset().enrol(data, label);
        reply(sender, "<white>[Sentinel] Signed up <accent>" + data.name() + "<white> as <accent>" + label
                + "<white>." + (dataset().collecting()
                ? " <white>Recording already running."
                : " <white>Start with <accent>/ai ml data collect<white>."));
    }

    private void remove(CommandSender sender, String[] args) {
        SentinelDataset.Entry entry = args.length < 2 ? null : dataset().byName(args[1]);
        if (entry == null) {
            reply(sender, "<white>[Sentinel] Nobody called <accent>" + (args.length < 2 ? "?" : args[1]) + "<white> is on the roster.");
            return;
        }
        dataset().unenrol(entry.uuid());
        reply(sender, "<white>[Sentinel] Removed <accent>" + entry.name() + "<white> from the roster.");
    }

    private void start(CommandSender sender) {
        if (dataset().roster().isEmpty()) {
            reply(sender, "<white>[Sentinel] Nobody is signed up. <accent>/ai ml data add cheater|legit <player>");
            return;
        }
        int started = dataset().start();
        reply(sender, "<white>[Sentinel] Recording <accent>" + started
                + "<white> player(s) (schema v9, every 2s). <accent>/ai ml data stop<white> saves everything.");
    }

    private void stop(CommandSender sender) {
        if (!dataset().serviceAccepts()) {
            reply(sender, "<white>[Sentinel] Service does not accept schema v9 yet.");
            return;
        }
        Map<String, CompletableFuture<Integer>> results = dataset().stop();
        if (results.isEmpty()) {
            reply(sender, "<white>[Sentinel] Stopped. Nothing captured yet.");
            return;
        }
        if (!plugin.api().datasetAccess()) {
            reply(sender, "<white>Saving captures in <accent>plugins/OculusAI/datasets<white>.");
        } else {
            reply(sender, "<white>[Sentinel] Stopped, sending <accent>" + results.size() + "<white> session(s)...");
        }
        results.forEach((name, future) -> future.thenAccept(stored -> plugin.mainThread().run(() ->
                reply(sender, stored == null
                        ? "<white>[Sentinel] <accent>" + name + "<white>: could not save the capture."
                        : "<white>[Sentinel] <accent>" + name + "<white>: <accent>" + stored + "<white> windows saved."))));
    }

    private void list(CommandSender sender) {
        if (dataset().roster().isEmpty()) {
            reply(sender, "<white>[Sentinel] Roster is empty.");
            return;
        }
        reply(sender, dataset().collecting()
                ? "<white>[Sentinel] Recording active:"
                : "<white>[Sentinel] Roster (idle):");
        for (SentinelDataset.Entry entry : dataset().roster()) {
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
        if (args.length == 2 && args[0].equalsIgnoreCase("add")) {
            return filter(List.of("cheater", "legit"), args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("add")) {
            return onlineNames(args[2]);
        }
        if (args.length == 2 && args[0].toLowerCase(Locale.ROOT).startsWith("rem")) {
            List<String> names = new ArrayList<>();
            for (SentinelDataset.Entry entry : dataset().roster()) {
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
