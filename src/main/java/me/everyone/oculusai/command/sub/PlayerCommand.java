package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.core.Msg;
import org.bukkit.command.CommandSender;

public final class PlayerCommand extends SubCommand {

    public PlayerCommand(OculusAI plugin) {
        super(plugin, "player", List.of("pl", "info"), "oculusai.alerts",
                "/oai player <nick>", "View a player's suspicion data.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            replyKey(sender, "player-cmd.usage", Map.of("value", "/oai player <nick>"));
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
        replyKey(sender, "player-cmd.session-summary", Map.of(
                "time", duration, "brand", brand == null || brand.isEmpty() ? "—" : brand,
                "ping", Integer.toString(player.getPing()),
                "sensitivity", sensitivity < 0 ? "—" : "~" + sensitivity + "%"));
        replyKey(sender, "player-cmd.detection-summary", Map.of(
                "buffer", Msg.round(data.buffer(), 1), "max", Msg.round(plugin.config().bufferMax(), 0),
                "current", data.windowsAnalysed() == 0 ? "—" : Msg.probability(
                        data.displayProbability(!plugin.detection().mathEnabled())),
                "windows", Integer.toString(data.windowsAnalysed())));
        replyKey(sender, "player-cmd.top-summary", Map.of("top", top.isEmpty() ? "—" : top));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length != 1) return List.of();
        return onlineNames(args[0]);
    }
}
