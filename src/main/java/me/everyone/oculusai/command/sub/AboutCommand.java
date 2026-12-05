package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.command.CommandSender;

public final class AboutCommand extends SubCommand {

    public AboutCommand(OculusAI plugin) {
        super(plugin, "about", List.of("ver", "version"), "oculusai.command",
                "/ai about", "Show plugin, theme, version, active model and API info.", false);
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
    }
}
