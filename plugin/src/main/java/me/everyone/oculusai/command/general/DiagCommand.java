package me.everyone.oculusai.command.general;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.core.threading.LagGuard;
import me.everyone.oculusai.network.ApiClient;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.PacketManager;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class DiagCommand extends SubCommand {

    public DiagCommand(OculusAI plugin) {
        super(plugin, "diag", List.of("diagnostics", "health", "status"), "oculusai.command",
                "/ai diag", "Show live API latency, LagGuard, model, and PacketAPI diagnostics.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        ApiClient api = plugin.api();
        LagGuard lag = plugin.ticks().lagGuard();

        String version = plugin.buildVersion();
        String flavour = plugin.buildFlavour();
        String fullVersion = flavour.isBlank() ? version : version + " (" + flavour + ")";
        String platform = plugin.platform().folia() ? "Folia" : "Paper/Bukkit";

        String backend = "inactive";
        if (PacketAPI.isInitialized()) {
            PacketManager pm = PacketAPI.get();
            try {
                backend = pm.backend().displayName() + " (v" + pm.apiVersion() + ", ch=" + pm.injectedCount() + ")";
            } catch (NoSuchMethodError | NoClassDefFoundError ignored) {
                backend = "PacketAPI (ch=" + pm.injectedCount() + ")";
            }
        }

        String apiStatus = api.reachable() ? "<green>ONLINE" : "<red>OFFLINE";
        String modelName = api.activeModelName().isBlank() ? api.activeModelChoice() : api.activeModelName();
        if (modelName.isBlank()) modelName = "—";
        String plan = api.servicePlan().isBlank() ? "—" : api.servicePlan();

        long p50 = api.latencyPercentile(50);
        long p95 = api.latencyPercentile(95);
        String rtt = p50 < 0 ? "<gray>no samples"
                : String.format(Locale.US, "<green>p50=%dms <dark_gray>/ <yellow>p95=%dms", p50, p95);

        String lagState;
        if (lag.serverLagging()) {
            lagState = "<red>LAGGING (" + lag.lastSpikeDurationMs() + "ms)";
        } else if (lag.totalSpikes() == 0) {
            lagState = "<green>stable <dark_gray>(0 spikes)";
        } else {
            long agoSec = Math.max(0L, (System.currentTimeMillis() - lag.lastSpikeAtMs()) / 1000L);
            lagState = "<green>stable <dark_gray>(" + lag.totalSpikes() + " spikes, last "
                    + agoSec + "s ago: " + lag.lastSpikeDurationMs() + "ms)";
        }

        reply(sender, "<accent><bold>OculusAI Diagnostics</bold> <dark_gray>| <white>v" + fullVersion + " <dark_gray>(" + platform + ")");
        reply(sender, "<gray>Packets: <white>" + backend);
        reply(sender, "<gray>API: " + apiStatus + " <dark_gray>| <gray>plan <white>" + plan
                + " <dark_gray>| <gray>model <accent>" + modelName
                + " <dark_gray>(ticks=" + api.predictWindowTicks(plugin.config().windowTicks()) + ")");
        reply(sender, "<gray>Predict RTT: " + rtt
                + " <dark_gray>| <gray>failures <white>" + api.failuresCount()
                + " <dark_gray>| <gray>timeouts <white>" + api.timeoutsCount());
        reply(sender, "<gray>LagGuard: " + lagState
                + " <dark_gray>| <gray>analysing <white>" + api.analysedPlayers() + "/" + api.onlinePlayers());

        Player about = args.length > 0 ? plugin.getServer().getPlayerExact(args[args.length - 1]) : null;
        if (about == null && sender instanceof Player self) {
            about = self;
        }
        String movement = about == null ? null : plugin.checks().movementStatus(about);
        if (movement != null) {
            reply(sender, "<gray>Movement of <white>" + about.getName() + "<gray>: " + movement);
        }
    }
}
