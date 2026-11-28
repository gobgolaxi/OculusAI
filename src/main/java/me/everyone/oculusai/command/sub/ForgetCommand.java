package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.command.CommandSender;

public final class ForgetCommand extends SubCommand {

    public ForgetCommand(OculusAI plugin) {
        super(plugin, "forget", List.of("clear", "reset"), "oculusai.alerts",
                "/oai forget <player>", "Drop the current suspicion and start over.", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            replyKey(sender, "forget.usage", Map.of("value", usageText()));
            return;
        }

        PlayerData data = plugin.data().byName(args[0]);
        if (data == null) {
            replyKey(sender, "shared.player-offline");
            return;
        }

        plugin.punishments().forget(data.uuid());
        // Only here. The same method runs on every quit and on every bypass
        // toggle, and neither of those is anybody saying "wipe this player".
        plugin.banCounter().forget(data.uuid());
        plugin.detection().forget(data.uuid());
        // Журнал теперь переживает перезапуск, поэтому забытый игрок должен
        // уходить и оттуда: иначе он остаётся в списке подозрительных с
        // буфером, которого у него больше нет.
        plugin.journal().forget(data.uuid());
        // И записанные секунды тоже: реплей это доказательство подозрения, а
        // снятое подозрение не должно оставлять за собой записей.
        plugin.replays().forget(data.uuid());
        data.recording(false, null);
        data.clearRecorded();
        data.clearWindow();
        data.resetBuffer();

        replyKey(sender, "forget.done", Map.of("player", data.name()));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        return args.length == 1 ? onlineNames(args[0]) : List.of();
    }
}
