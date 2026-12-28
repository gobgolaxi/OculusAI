package me.everyone.oculusai.command.ml;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.detection.stats.SuspicionBuffer;
import org.bukkit.command.CommandSender;

public final class BufferModeCommand extends SubCommand {

    public BufferModeCommand(OculusAI plugin) {
        super(plugin, "buffermode", List.of("bufmode", "bmode"), "oculusai.admin",
                "/ai buffermode <cusum|linear|ewma>",
                "Switch ML suspicion accumulator mode (LLR-CUSUM / Linear / EWMA).", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        String current = plugin.config().bufferMode();
        if (args.length == 0) {
            reply(sender, "<white>Buffer mode: <accent><bold>" + current.toUpperCase(Locale.ROOT)
                    + "</bold> <gray>(available: cusum, linear, ewma)");
            return;
        }
        String raw = args[0].trim().toLowerCase(Locale.ROOT);
        if (!raw.equals("cusum") && !raw.equals("llr") && !raw.equals("llr-cusum")
                && !raw.equals("linear") && !raw.equals("ewma") && !raw.equals("ema")) {
            reply(sender, "<white>Usage: <accent>/ai buffermode <cusum|linear|ewma>");
            return;
        }
        String mode = SuspicionBuffer.normaliseMode(raw);
        plugin.getConfig().set("buffer.mode", mode);
        plugin.saveConfig();
        plugin.reloadEverything();
        reply(sender, "<white>Buffer mode set to <accent><bold>" + mode.toUpperCase(Locale.ROOT) + "</bold><white>.");
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            String prefix = args[0] == null ? "" : args[0].toLowerCase(Locale.ROOT);
            return SuspicionBuffer.MODES.stream().filter(m -> m.startsWith(prefix)).toList();
        }
        return List.of();
    }
}
