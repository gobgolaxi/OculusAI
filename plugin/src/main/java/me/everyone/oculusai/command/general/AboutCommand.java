package me.everyone.oculusai.command.general;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.PacketManager;
import me.everyone.packetapi.metrics.PacketMetrics;
import org.bukkit.command.CommandSender;

public final class AboutCommand extends SubCommand {

    public AboutCommand(OculusAI plugin) {
        super(plugin, "about", List.of("ver", "version"), "oculusai.command",
                "/ai about", "Show plugin, theme, version, active model, API and PacketAPI info.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        String themeName = plugin.lang().text("theme." + plugin.theme().current().id());
        String version = plugin.buildVersion();
        String flavour = plugin.buildFlavour();
        String fullVersion = flavour.isBlank() ? version : version + " (" + flavour + ")";
        String model = plugin.api().activeModelName();
        if (model == null || model.isBlank()) {
            model = plugin.api().activeModelChoice();
        }
        if (model == null || model.isBlank()) {
            model = "—";
        }
        String apiUrl = plugin.config().apiUrl();
        if (apiUrl == null || apiUrl.isBlank()) {
            apiUrl = "—";
        }

        replyKey(sender, "about.plugin", Map.of("value", plugin.getDescription().getName()));
        replyKey(sender, "about.theme", Map.of("value", themeName));
        replyKey(sender, "about.version", Map.of("value", fullVersion));
        replyKey(sender, "about.model", Map.of("value", model));
        replyKey(sender, "about.api", Map.of("value", apiUrl));

        if (!PacketAPI.isInitialized()) {
            reply(sender, "<gray>PacketAPI: <red>inactive");
            return;
        }
        PacketManager pm = PacketAPI.get();
        PacketMetrics m = pm.metrics();
        String backendName = "PacketAPI";
        try {
            backendName = pm.backend().displayName();
        } catch (NoSuchMethodError | NoClassDefFoundError ignored) {
        }
        reply(sender, String.format(Locale.US,
                "<gray>PacketAPI: <green>active <dark_gray>[<accent>%s<dark_gray>] <dark_gray>| <white>v%s <dark_gray>(MC %s) "
                        + "<dark_gray>| <gray>channels <accent>%d <dark_gray>| <gray>listeners <accent>%d",
                backendName, pm.apiVersion(), pm.version(), pm.injectedCount(), pm.listenerCount()));
        reply(sender, String.format(Locale.US,
                "<gray>PacketAPI load: <accent>%.2f%% CPU <dark_gray>| <white>avg %.1fµs "
                        + "<dark_gray>| <white>%.0f pkt/s <dark_gray>| <gray>bypass <white>%.1f%%",
                m.cpuLoadPercent(), m.avgDispatchMicros(), m.dispatchedPerSecond(), m.bypassRatioPercent()));
        reply(sender, String.format(Locale.US,
                "<gray>Packets: <white>in %d <dark_gray>/ <white>out %d "
                        + "<dark_gray>/ <gray>cancel <white>%d <dark_gray>/ <gray>silent <white>%d",
                m.inboundDispatched(), m.outboundDispatched(), m.cancelled(), m.silentSent()));
    }
}
