package me.everyone.oculusai.command.sub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.util.player.PlayerData;
import me.everyone.oculusai.util.storage.CrystalDataset;
import org.bukkit.command.CommandSender;

public final class CrystalDataCommand extends SubCommand {

    private static final List<String> ACTIONS = List.of("add", "rem", "collect", "stop", "list");

    public CrystalDataCommand(OculusAI plugin) {
        super(plugin, "datacrystal", List.of("crystaldata"), "oculusai.data",
                "/ai ml crystal add|rem|collect|stop|list",
                "Record the crystal PvP dataset (CrystalAura, AutoCrystal).", false);
    }

    private CrystalDataset dataset() {
        return plugin.crystalData();
    }

    public void executeSilent(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> {
                if (args.length >= 3 && (args[1].equalsIgnoreCase("cheater") || args[1].equalsIgnoreCase("legit"))) {
                    PlayerData data = plugin.data().byName(args[2]);
                    if (data != null) {
                        dataset().enrol(data, args[1].toLowerCase(Locale.ROOT));
                    }
                }
            }
            case "rem", "remove" -> {
                if (args.length >= 2) {
                    CrystalDataset.Entry entry = dataset().byName(args[1]);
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
                        ? "<accent>[Crystal] " + name + "<white>: save failed."
                        : "<accent>[Crystal] " + name + "<white>: <accent>" + stored + "<white> windows."))));
    }
    public void execute(CommandSender sender, String[] args) {
        String action = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "add" -> add(sender, args);
            case "rem", "remove" -> remove(sender, args);
            case "collect", "start" -> start(sender);
            case "stop" -> stop(sender);
            case "list" -> list(sender);
            default -> replyKey(sender, "crystal-data.usage");
        }
    }

    private void add(CommandSender sender, String[] args) {
        if (args.length < 3 || !(args[1].equalsIgnoreCase("cheater") || args[1].equalsIgnoreCase("legit"))) {
            replyKey(sender, "crystal-data.usage");
            return;
        }
        PlayerData data = plugin.data().byName(args[2]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        String label = args[1].toLowerCase(Locale.ROOT);
        dataset().enrol(data, label);
        replyKey(sender, "crystal-data.added", Map.of("player", data.name(), "label", label));
    }

    private void remove(CommandSender sender, String[] args) {
        CrystalDataset.Entry entry = args.length < 2 ? null : dataset().byName(args[1]);
        if (entry == null) {
            replyKey(sender, "crystal-data.unknown", Map.of("player", args.length < 2 ? "?" : args[1]));
            return;
        }
        dataset().unenrol(entry.uuid());
        replyKey(sender, "crystal-data.removed", Map.of("player", entry.name()));
    }

    private void start(CommandSender sender) {
        if (dataset().roster().isEmpty()) {
            replyKey(sender, "crystal-data.empty");
            return;
        }
        int started = dataset().start();
        replyKey(sender, "crystal-data.started", Map.of("value", Integer.toString(started)));
    }

    private void stop(CommandSender sender) {
        if (!dataset().serviceAccepts()) {
            replyKey(sender, "crystal-data.service-old");
            return;
        }
        Map<String, CompletableFuture<Integer>> results = dataset().stop();
        if (results.isEmpty()) {
            replyKey(sender, "crystal-data.nothing");
            return;
        }
        if (!plugin.api().datasetAccess()) {
            reply(sender, "<white>Saving captures in <accent>plugins/OculusAI/datasets<white>.");
        } else {
            replyKey(sender, "crystal-data.sending", Map.of("value", Integer.toString(results.size())));
        }
        results.forEach((name, future) -> future.thenAccept(stored -> plugin.mainThread().run(() ->
                reportSaved(sender, name, stored))));
    }

    private void reportSaved(CommandSender sender, String name, Integer stored) {
        if (stored == null && !plugin.api().datasetAccess()) {
            reply(sender, "<accent>" + name + "<white>: could not save the local capture.");
            return;
        }
        replyKey(sender, stored == null ? "crystal-data.failed" : "crystal-data.saved",
                Map.of("player", name, "value", stored == null ? "0" : stored.toString()));
    }

    private void list(CommandSender sender) {
        if (dataset().roster().isEmpty()) {
            replyKey(sender, "crystal-data.empty");
            return;
        }
        replyKey(sender, dataset().collecting() ? "crystal-data.list-recording" : "crystal-data.list-idle");
        for (CrystalDataset.Entry entry : dataset().roster()) {
            int recorded = dataset().recorded(entry.uuid());
            replyKey(sender, "crystal-data.list-line", Map.of(
                    "player", entry.name(),
                    "label", entry.label(),
                    "value", recorded < 0 ? "offline" : Integer.toString(recorded)));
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
            for (CrystalDataset.Entry entry : dataset().roster()) {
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
