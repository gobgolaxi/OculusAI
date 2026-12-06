package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.command.CommandSender;

public final class ProfileCommand extends SubCommand {

    public ProfileCommand(OculusAI plugin) {
        super(plugin, "profile", List.of("player", "prof", "info"), "oculusai.alerts",
                "/ai player <nick>", "View a player's suspicion profile.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            replyKey(sender, "player-cmd.usage", Map.of("value", "/ai profile <nick>"));
            return;
        }

        PlayerData data = plugin.data().byName(args[0]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }

        plugin.platform().onEntity(data.player(), () -> show(sender, data));
    }

    private void show(CommandSender sender, PlayerData data) {
        var player = data.player();
        String brand = player.getClientBrandName();
        if (brand != null) {
            brand = brand.replaceAll("[^\\p{L}\\p{N}_.:/+ -]", "").strip();
            brand = brand.substring(0, Math.min(brand.length(), 32));
        }
        int sensitivity = data.estimatedSensitivity();
        String top = data.topProbabilities().stream().map(Msg::probability)
                .collect(Collectors.joining(" / "));
        long seconds = Math.max(0, System.currentTimeMillis() - data.sessionStartedAt()) / 1000;
        String duration = seconds >= 3600 ? "%dh %02dm".formatted(seconds / 3600, seconds / 60 % 60)
                : "%dm %02ds".formatted(seconds / 60, seconds % 60);

        replyKey(sender, "player-cmd.header", Map.of("player", data.name()));
        replyKey(sender, "player-cmd.line-online", Map.of("time", duration));
        replyKey(sender, "player-cmd.line-client", Map.of("brand", brand == null || brand.isEmpty() ? "—" : brand));
        replyKey(sender, "player-cmd.line-ping", Map.of("ping", Integer.toString(player.getPing())));
        replyKey(sender, "player-cmd.line-sensitivity", Map.of("sensitivity", sensitivity < 0 ? "—" : "~" + sensitivity + "%"));
        replyKey(sender, "player-cmd.line-buffer", Map.of(
                "buffer", Msg.round(data.buffer(), 1),
                "max", Msg.round(plugin.config().bufferMax(), 0)));
        replyKey(sender, "player-cmd.line-score", Map.of(
                "current", data.windowsAnalysed() == 0 ? "—" : Msg.probability(
                        data.displayProbability(!plugin.detection().mathEnabled()))));
        replyKey(sender, "player-cmd.line-windows", Map.of(
                "windows", Integer.toString(data.windowsAnalysed())));
        replyKey(sender, "player-cmd.top-summary", Map.of("top", top.isEmpty() ? "—" : top));
        var sentinel = data.sentinelVerdict();
        if (sentinel != null) {
            String color = switch (sentinel.label()) {
                case "CHEAT" -> "<red>";
                case "SUSPECT" -> "<gold>";
                case "WATCH" -> "<yellow>";
                default -> "<green>";
            };
            reply(sender, "<gray>Sentinel: " + color + sentinel.label()
                    + " <white>(" + Msg.probability(sentinel.probability()) + ")"
                    + (sentinel.topReasons().isEmpty() ? "" : " <dark_gray>[<gray>" + sentinel.reasonsSummary() + "<dark_gray>]"));
        } else {
            reply(sender, "<gray>Sentinel: <dark_gray>—");
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        return onlineNames(args[0]);
    }
}
