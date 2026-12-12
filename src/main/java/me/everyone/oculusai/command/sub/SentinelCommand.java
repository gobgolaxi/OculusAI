package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.detection.sentinel.SentinelTracker;
import me.everyone.oculusai.detection.sentinel.SentinelVerdict;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;

public final class SentinelCommand extends SubCommand {

    public SentinelCommand(OculusAI plugin) {
        super(plugin, "sentinel", List.of("sent"), "oculusai.data",
                "/ai sentinel <record|stop|status|inspect> ...",
                "Record Sentinel (v9) dataset sessions or inspect a player's Sentinel verdict.",
                false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            usage(sender);
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "record" -> record(sender, args);
            case "stop" -> stop(sender, args);
            case "status", "list" -> status(sender);
            case "inspect", "info" -> inspect(sender, args);
            default -> usage(sender);
        }
    }

    private void record(CommandSender sender, String[] args) {
        if (!canRecord(sender)) {
            replyKey(sender, "command.no-permission");
            return;
        }
        if (args.length < 3) {
            reply(sender, "<white>Usage: <accent>/ai sentinel record <player> <legit|cheat>");
            return;
        }
        PlayerData data = plugin.data().byName(args[1]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        String rawLabel = args[2].toLowerCase(Locale.ROOT);
        if (!rawLabel.equals("legit") && !rawLabel.equals("cheat") && !rawLabel.equals("cheater")) {
            reply(sender, "<white>Label must be <accent>legit<white> or <accent>cheat<white>.");
            return;
        }
        if (!plugin.sentinel().startRecording(data, rawLabel)) {
            reply(sender, "<white>Could not start Sentinel recording.");
            return;
        }
        reply(sender, "<white>Recording Sentinel v9 for <accent>" + data.name()
                + " <white>as <accent>" + (rawLabel.equals("legit") ? "legit" : "cheater")
                + "<white>. Stop with <accent>/ai sentinel stop " + data.name());
    }

    private void stop(CommandSender sender, String[] args) {
        if (!canRecord(sender)) {
            replyKey(sender, "command.no-permission");
            return;
        }
        if (args.length >= 2) {
            PlayerData data = plugin.data().byName(args[1]);
            UUID uuid = data != null ? data.uuid() : findRecordingUuid(args[1]);
            if (uuid == null || !plugin.sentinel().isRecording(uuid)) {
                reply(sender, "<white>No active Sentinel recording for <accent>" + args[1] + "<white>.");
                return;
            }
            stopOne(sender, uuid, data != null ? data.name() : args[1]);
            return;
        }
        List<SentinelTracker.RecordingInfo> active = plugin.sentinel().activeRecordings();
        if (active.isEmpty()) {
            reply(sender, "<white>No active Sentinel recordings.");
            return;
        }
        for (SentinelTracker.RecordingInfo info : active) {
            stopOne(sender, info.uuid(), info.player());
        }
    }

    private void stopOne(CommandSender sender, UUID uuid, String name) {
        plugin.sentinel().stopRecording(uuid).whenComplete((stored, failure) ->
                plugin.mainThread().run(() -> {
                    if (failure != null || stored == null) {
                        reply(sender, "<white>Sentinel upload queued for <accent>" + name + "<white>.");
                    } else {
                        reply(sender, "<white>Sentinel session saved for <accent>" + name
                                + " <white>(<accent>" + stored + "<white> windows).");
                    }
                }));
    }

    private void status(CommandSender sender) {
        List<SentinelTracker.RecordingInfo> active = plugin.sentinel().activeRecordings();
        reply(sender, "<white>Sentinel model ready: <accent>" + (plugin.api().sentinelModel() ? "yes" : "no")
                + "<white> | Active recordings: <accent>" + active.size());
        for (SentinelTracker.RecordingInfo info : active) {
            long sec = Math.max(0L, (System.currentTimeMillis() - info.startedAtMs()) / 1000L);
            reply(sender, "<gray>- <white>" + info.player()
                    + " <dark_gray>[<accent>" + info.label() + "<dark_gray>] "
                    + "<white>" + info.samples() + " windows (" + sec + "s)");
        }
    }

    private void inspect(CommandSender sender, String[] args) {
        if (args.length < 2) {
            reply(sender, "<white>Usage: <accent>/ai sentinel inspect <player>");
            return;
        }
        PlayerData data = plugin.data().byName(args[1]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        SentinelVerdict verdict = data.sentinelVerdict();
        double[] snap = plugin.sentinel().snapshot(data.uuid());
        if (verdict == null) {
            reply(sender, "<white>Sentinel [<accent>" + data.name() + "<white>]: <gray>no verdict yet");
        } else {
            reply(sender, "<white>Sentinel [<accent>" + data.name() + "<white>]: <accent>"
                    + verdict.label() + " <white>(" + Msg.probability(verdict.probability())
                    + ") <gray>[" + verdict.reasonsSummary() + "]");
        }
        reply(sender, "<gray>Distinct checks (60s): <white>" + (int) snap[20]
                + " <gray>| Co-occurrences: <white>" + (int) snap[21]
                + " <gray>| Ping: <white>" + Math.round(snap[22]) + "ms"
                + " <gray>| TPS min: <white>" + String.format(Locale.ROOT, "%.1f", snap[24]));
    }

    private UUID findRecordingUuid(String name) {
        for (SentinelTracker.RecordingInfo info : plugin.sentinel().activeRecordings()) {
            if (info.player().equalsIgnoreCase(name)) {
                return info.uuid();
            }
        }
        return null;
    }

    private boolean canRecord(CommandSender sender) {
        return plugin.api().datasetAccess() && (sender instanceof ConsoleCommandSender
                || sender.isOp() || sender.hasPermission("oculusai.admin")
                || (sender.hasPermission("oculusai.command") && sender.hasPermission("oculusai.data")));
    }

    private void usage(CommandSender sender) {
        reply(sender, "<white>Usage: <accent>/ai sentinel record <player> <legit|cheat>");
        reply(sender, "<white>       <accent>/ai sentinel stop [player]");
        reply(sender, "<white>       <accent>/ai sentinel status | inspect <player>");
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            String typed = args[0].toLowerCase(Locale.ROOT);
            return List.of("record", "stop", "status", "inspect").stream()
                    .filter(opt -> opt.startsWith(typed))
                    .toList();
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && (action.equals("record") || action.equals("stop") || action.equals("inspect"))) {
            return onlineNames(args[1]);
        }
        if (args.length == 3 && action.equals("record")) {
            String typed = args[2].toLowerCase(Locale.ROOT);
            return List.of("legit", "cheat").stream()
                    .filter(opt -> opt.startsWith(typed))
                    .toList();
        }
        return List.of();
    }
}
