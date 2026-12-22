package me.everyone.oculusai.command.moderation;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.command.CommandSender;

public final class ProfileCommand extends SubCommand {

    private static final String GRAY_GRAD = "<gradient:#d4d4d8:#71717a>";
    private static final String NAME_GRAD = "<gradient:#ffffff:#a1a1aa>";

    public ProfileCommand(OculusAI plugin) {
        super(plugin, "player", List.of("prof", "info"), "oculusai.alerts",
                "/ai player <nick>", "View a player's suspicion profile.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            replyKey(sender, "player-cmd.usage", Map.of("value", "/ai player <nick>"));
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
        var theme = plugin.theme().current();
        String accentOpen = "<gradient:" + theme.primary() + ":" + theme.secondary() + ">";
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());

        String brand = player.getClientBrandName();
        if (brand != null) {
            brand = brand.replaceAll("[^\\p{L}\\p{N}_.:/+ -]", "").strip();
            brand = brand.substring(0, Math.min(brand.length(), 32));
        }
        String brandText = (brand == null || brand.isEmpty()) ? "—" : brand;
        int sensitivity = data.estimatedSensitivity();
        String sensText = sensitivity < 0 ? "—" : "~" + sensitivity + "%";
        String top = data.topProbabilities().stream().map(Msg::probability)
                .collect(Collectors.joining(" / "));
        long seconds = Math.max(0, System.currentTimeMillis() - data.sessionStartedAt()) / 1000;
        String duration = seconds >= 3600 ? "%dh %02dm".formatted(seconds / 3600, seconds / 60 % 60)
                : "%dm %02ds".formatted(seconds / 60, seconds % 60);
        int ping = 0;
        try {
            ping = player.getPing();
        } catch (Throwable ignored) {
        }

        String scoreText = data.windowsAnalysed() == 0
                ? "<white>—"
                : accentOpen + Msg.probability(data.displayProbability(!plugin.detection().mathEnabled())) + "</gradient>";
        String bufText = accentOpen + Msg.round(data.buffer(), 1) + "</gradient><white>/" + Msg.round(plugin.config().bufferMax(), 0);
        String topText = top.isEmpty() ? "<white>—" : accentOpen + top + "</gradient>";

        sendRaw(sender, "<gray>@" + NAME_GRAD + "<bold>" + data.name() + "</bold></gradient>");
        sendRaw(sender, GRAY_GRAD + (ru ? "Онлайн:" : "Online:") + "</gradient> <white>" + duration
                + " <dark_gray>| " + GRAY_GRAD + (ru ? "Пинг:" : "Ping:") + "</gradient> <white>" + ping + " ms");
        sendRaw(sender, GRAY_GRAD + (ru ? "Клиент:" : "Client:") + "</gradient> <white>" + brandText
                + " <dark_gray>| " + GRAY_GRAD + (ru ? "Сенса:" : "Sens:") + "</gradient> <white>" + sensText);
        sendRaw(sender, GRAY_GRAD + (ru ? "Оценка:" : "Score:") + "</gradient> " + scoreText
                + " <dark_gray>| " + GRAY_GRAD + (ru ? "Буфер:" : "Buffer:") + "</gradient> " + bufText
                + " <dark_gray>| " + GRAY_GRAD + (ru ? "Окон:" : "Windows:") + "</gradient> <white>" + data.windowsAnalysed());
        sendRaw(sender, GRAY_GRAD + (ru ? "Топ:" : "Top:") + "</gradient> " + topText);

        double missRate = data.checkState().profileMissRate();
        sendRaw(sender, GRAY_GRAD + (ru ? "Промахи (оценка):" : "Misses (estimate):") + "</gradient> "
                + (Double.isNaN(missRate) ? "<white>—" : accentOpen + Msg.probability(missRate) + "</gradient>"));

        var sentinel = data.sentinelVerdict();
        if (sentinel != null) {
            String reasons = sentinel.topReasons().isEmpty()
                    ? ""
                    : " <dark_gray>[<white>" + sentinel.reasonsSummary() + "<dark_gray>]";
            sendRaw(sender, GRAY_GRAD + "Sentinel:</gradient> "
                    + accentOpen + sentinel.label() + "</gradient>"
                    + " <white>(" + Msg.probability(sentinel.probability()) + ")" + reasons);
        } else {
            sendRaw(sender, GRAY_GRAD + "Sentinel:</gradient> <white>—");
        }
        var modNotes = plugin.modNotes().forTarget(data.name(), 2);
        if (!modNotes.isEmpty()) {
            sendRaw(sender, GRAY_GRAD + (ru ? "Заметки модераторов:" : "Mod notes:") + "</gradient>");
            for (var n : modNotes) {
                sendRaw(sender, "<dark_gray> • <gray>" + n.author() + ": <white>" + n.text());
            }
        }
    }

    private static void sendRaw(CommandSender sender, String line) {
        sender.sendMessage(Msg.parse(line));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        return onlineNames(args[0]);
    }
}
