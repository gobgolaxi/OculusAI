package me.everyone.oculusai.command.sub;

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

    public SentinelDataCommand(OculusAI plugin) {
        super(plugin, "sentineldata", List.of(), "oculusai.data",
                "/ai ml data add|collect|stop|rem|list", "Record Oculus Sentinel datasets.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            reply(sender, "<white>Usage: <accent>/ai ml data add|collect|stop|rem|list");
            return;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        SentinelDataset dataset = plugin.sentinelData();
        switch (sub) {
            case "add" -> {
                if (args.length < 3) {
                    reply(sender, "<white>Usage: <accent>/ai ml data add cheater|legit <nick>");
                    return;
                }
                String label = args[1].toLowerCase(Locale.ROOT);
                if (!label.equals("cheater") && !label.equals("legit")) {
                    reply(sender, "<white>Label must be <accent>cheater <white>or <accent>legit");
                    return;
                }
                PlayerData target = plugin.data().byName(args[2]);
                if (target == null) {
                    replyKey(sender, "shared.player-offline");
                    return;
                }
                dataset.enrol(target, label);
                reply(sender, "<white>[Sentinel] Enrolled <accent>" + target.name() + " <white>as <accent>" + label);
            }
            case "rem", "remove" -> {
                if (args.length < 2) {
                    reply(sender, "<white>Usage: <accent>/ai ml data rem <nick>");
                    return;
                }
                SentinelDataset.Entry entry = dataset.byName(args[1]);
                if (entry == null || !dataset.unenrol(entry.uuid())) {
                    reply(sender, "<white>[Sentinel] Not in roster: <accent>" + args[1]);
                    return;
                }
                reply(sender, "<white>[Sentinel] Removed <accent>" + entry.name());
            }
            case "collect", "train", "start" -> {
                if (dataset.roster().isEmpty()) {
                    reply(sender, "<white>[Sentinel] Roster is empty. Add players first.");
                    return;
                }
                int started = dataset.start();
                reply(sender, "<white>[Sentinel] Recording started for <accent>" + started + " <white>player(s).");
            }
            case "stop" -> {
                Map<String, CompletableFuture<Integer>> pending = dataset.stop();
                if (pending.isEmpty()) {
                    reply(sender, "<white>[Sentinel] Recording stopped (0 windows captured).");
                    return;
                }
                reply(sender, "<white>[Sentinel] Uploading <accent>" + pending.size() + " <white>session(s)...");
                pending.forEach((name, future) -> future.thenAccept(stored ->
                        plugin.mainThread().run(() -> reply(sender, "<white>[Sentinel] <accent>" + name
                                + " <white>-> <accent>" + (stored == null ? "queued" : stored + " windows")))));
            }
            case "list" -> {
                if (dataset.roster().isEmpty()) {
                    reply(sender, "<white>[Sentinel] Roster is empty.");
                    return;
                }
                reply(sender, "<white>[Sentinel] Roster (" + (dataset.collecting() ? "recording" : "idle") + "):");
                for (SentinelDataset.Entry entry : dataset.roster()) {
                    int count = dataset.recorded(entry.uuid());
                    reply(sender, "<gray>- <white>" + entry.name() + " <dark_gray>(" + entry.label()
                            + ", " + Math.max(0, count) + "w)");
                }
            }
            default -> reply(sender, "<white>Usage: <accent>/ai ml data add|collect|stop|rem|list");
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return List.of("add", "collect", "stop", "rem", "list").stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("add")) {
            return List.of("cheater", "legit").stream()
                    .filter(s -> s.startsWith(args[1].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("add")) {
            return onlineNames(args[2]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("rem") || args[0].equalsIgnoreCase("remove"))) {
            return plugin.sentinelData().roster().stream()
                    .map(SentinelDataset.Entry::name)
                    .filter(n -> n.toLowerCase(Locale.ROOT).startsWith(args[1].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        return List.of();
    }
}
