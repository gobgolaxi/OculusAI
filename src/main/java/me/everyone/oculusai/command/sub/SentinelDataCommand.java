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

    public void executeSilent(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> {
                if (args.length >= 3) {
                    String rawLabel = args[1].toLowerCase(Locale.ROOT);
                    String label = switch (rawLabel) {
                        case "legit" -> "legit";
                        case "cheat", "cheater" -> "cheater";
                        default -> null;
                    };
                    PlayerData data = label == null ? null : plugin.data().byName(args[2]);
                    if (data != null) {
                        dataset().enrol(data, label);
                    }
                }
            }
            case "rem", "remove" -> {
                if (args.length >= 2) {
                    SentinelDataset.Entry entry = dataset().byName(args[1]);
                    if (entry != null) {
                        dataset().unenrol(entry.uuid());
                    }
                }
            }
            case "collect", "start" -> {
                if (!dataset().roster().isEmpty()) {
                    dataset().start();
                }
            }
            default -> {}
        }
    }

    public void executeStopOnlyNonEmpty(CommandSender sender) {
        if (!dataset().serviceAccepts()) {
            return;
        }
        Map<String, CompletableFuture<Integer>> results = dataset().stop();
        if (results.isEmpty()) {
            return;
        }
        results.forEach((name, future) -> future.thenAccept(stored -> plugin.mainThread().run(() ->
                reply(sender, stored == null
                        ? "<accent>[Sentinel] " + name + "<white>: save failed."
                        : "<accent>[Sentinel] " + name + "<white>: <accent>" + stored + "<white> windows."))));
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
            default -> reply(sender, "<accent>/ai ml data add cheater|legit &lt;player&gt; <gray>| rem | collect | stop | list");
        }
    }

    private void add(CommandSender sender, String[] args) {
        if (args.length < 3) {
            reply(sender, "<accent>/ai ml data add cheater|legit &lt;player&gt;");
            return;
        }
        String rawLabel = args[1].toLowerCase(Locale.ROOT);
        String label = switch (rawLabel) {
            case "legit" -> "legit";
            case "cheat", "cheater" -> "cheater";
            default -> null;
        };
        if (label == null) {
            reply(sender, "<accent>/ai ml data add cheater|legit &lt;player&gt;");
            return;
        }
        PlayerData data = plugin.data().byName(args[2]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        dataset().enrol(data, label);
        reply(sender, "<accent>[Sentinel] + " + data.name() + " <gray>(" + label + ")");
    }

    private void remove(CommandSender sender, String[] args) {
        SentinelDataset.Entry entry = args.length < 2 ? null : dataset().byName(args[1]);
        if (entry == null) {
            reply(sender, "<white>[Sentinel] <accent>" + (args.length < 2 ? "?" : args[1]) + "<white> not on roster.");
            return;
        }
        dataset().unenrol(entry.uuid());
        reply(sender, "<accent>[Sentinel] - " + entry.name());
    }

    private void start(CommandSender sender) {
        if (dataset().roster().isEmpty()) {
            reply(sender, "<white>[Sentinel] Roster empty. <accent>/ai ml data add cheater|legit &lt;player&gt;");
            return;
        }
        int started = dataset().start();
        reply(sender, "<white>[Sentinel] Recording <accent>" + started + "<white> — <accent>/ai ml data stop");
    }

    private void stop(CommandSender sender) {
        if (!dataset().serviceAccepts()) {
            reply(sender, "<white>[Sentinel] Service does not accept v9 yet.");
            return;
        }
        Map<String, CompletableFuture<Integer>> results = dataset().stop();
        if (results.isEmpty()) {
            reply(sender, "<white>[Sentinel] Stopped (0 windows).");
            return;
        }
        reply(sender, !plugin.api().datasetAccess()
                ? "<white>[Sentinel] Saving locally..."
                : "<white>[Sentinel] Saving <accent>" + results.size() + "<white>...");
        results.forEach((name, future) -> future.thenAccept(stored -> plugin.mainThread().run(() ->
                reply(sender, stored == null
                        ? "<accent>[Sentinel] " + name + "<white>: save failed."
                        : "<accent>[Sentinel] " + name + "<white>: <accent>" + stored + "<white> windows."))));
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
