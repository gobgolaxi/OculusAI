package me.everyone.oculusai.command;

import me.everyone.oculusai.core.Service;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.general.AboutCommand;
import me.everyone.oculusai.command.general.DiagCommand;
import me.everyone.oculusai.command.moderation.BanwaveCommand;
import me.everyone.oculusai.command.moderation.BypassCommand;
import me.everyone.oculusai.command.moderation.TrollCommand;
import me.everyone.oculusai.command.general.ConnectCommand;
import me.everyone.oculusai.command.ml.BufferModeCommand;
import me.everyone.oculusai.command.ml.MlCommand;
import me.everyone.oculusai.command.moderation.HistoryCommand;
import me.everyone.oculusai.command.general.HelpCommand;
import me.everyone.oculusai.command.general.MenuCommand;
import me.everyone.oculusai.command.general.LogsCommand;
import me.everyone.oculusai.command.moderation.ModCommand;
import me.everyone.oculusai.command.ml.MonitorCommand;
import me.everyone.oculusai.command.npc.NpcCommand;
import me.everyone.oculusai.command.ml.ProbCommand;
import me.everyone.oculusai.command.moderation.ProfileCommand;
import me.everyone.oculusai.command.moderation.PunishCommand;
import me.everyone.oculusai.command.general.ReloadCommand;
import me.everyone.oculusai.command.npc.TestWorldCommand;
import me.everyone.oculusai.command.general.UpdateCommand;
import me.everyone.oculusai.command.moderation.VerboseCommand;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

public final class Commands implements Service, CommandExecutor, TabCompleter {

    private final OculusAI plugin;
    private final List<SubCommand> subCommands = new ArrayList<>();

    public Commands(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        subCommands.clear();
        subCommands.add(new MenuCommand(plugin));
        subCommands.add(new LogsCommand(plugin));
        subCommands.add(new HelpCommand(plugin, this));
        subCommands.add(new AboutCommand(plugin));
        subCommands.add(new DiagCommand(plugin));
        subCommands.add(new HistoryCommand(plugin));
        subCommands.add(new ProbCommand(plugin));
        subCommands.add(new VerboseCommand(plugin));
        subCommands.add(new me.everyone.oculusai.command.moderation.AlertToggleCommand(plugin, false));
        subCommands.add(new me.everyone.oculusai.command.moderation.AlertToggleCommand(plugin, true));
        subCommands.add(new BypassCommand(plugin));
        subCommands.add(new MonitorCommand(plugin));
        subCommands.add(new ProfileCommand(plugin));
        subCommands.add(PunishCommand.kick(plugin));
        subCommands.add(PunishCommand.ban(plugin));
        subCommands.add(new BanwaveCommand(plugin));
        subCommands.add(new TrollCommand(plugin));
        subCommands.add(new MlCommand(plugin));
        subCommands.add(new BufferModeCommand(plugin));
        subCommands.add(new ModCommand(plugin));
        subCommands.add(new NpcCommand(plugin));
        subCommands.add(new TestWorldCommand(plugin));
        subCommands.add(new ConnectCommand(plugin));
        subCommands.add(new UpdateCommand(plugin));
        subCommands.add(new ReloadCommand(plugin));

        PluginCommand command = plugin.getCommand("oculusai");
        if (command == null) {
            plugin.getLogger().severe("/oculusai is missing from plugin.yml");
            return;
        }
        command.setExecutor(this);
        command.setTabCompleter(this);
    }

    public List<SubCommand> subCommands() {
        return subCommands;
    }

    public static boolean allowed(CommandSender sender, String permission) {
        return sender instanceof ConsoleCommandSender
                || sender.isOp()
                || sender.hasPermission("oculusai.admin")
                || sender.hasPermission(permission);
    }

    public boolean canUse(CommandSender sender, SubCommand subCommand) {
        boolean hasCommand = allowed(sender, "oculusai.command");
        if (subCommand instanceof MenuCommand) {
            return hasCommand || allowed(sender, "oculusai.menu");
        }
        if (subCommand instanceof MlCommand ml) {
            return ml.hasDatasetAccess(sender) || allowed(sender, "oculusai.admin");
        }
        if (subCommand.permission() != null) {
            return allowed(sender, subCommand.permission());
        }
        return hasCommand || allowed(sender, "oculusai.mod");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!plugin.isEnabled()) {
            return true;
        }
        SubCommand subCommand = find(args.length == 0 ? "menu" : args[0]);
        if (subCommand == null) {
            sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.unknown",
                    Map.of("label", label)));
            return true;
        }
        if (!canUse(sender, subCommand)) {
            sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.no-permission"));
            return true;
        }
        if (subCommand.playerOnly() && !(sender instanceof Player)) {
            sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.players-only"));
            return true;
        }

        if (args.length == 0) {
            subCommand.execute(sender, new String[0]);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("data") || sub.equals("dataset")) {
            MlCommand ml = findMl();
            if (ml != null) {
                if (!ml.hasDatasetAccess(sender)) {
                    ml.execute(sender, new String[0]);
                    return true;
                }
                ml.executeDataCommand(sender, Arrays.copyOfRange(args, 1, args.length));
                return true;
            }
        }
        subCommand.execute(sender, Arrays.copyOfRange(args, 1, args.length));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length <= 1) {
            String partial = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (SubCommand subCommand : subCommands) {
                if (!canUse(sender, subCommand)) {
                    continue;
                }
                if (subCommand.name().startsWith(partial)) {
                    names.add(subCommand.name());
                }
            }
            return names;
        }

        SubCommand subCommand = find(args[0]);
        if (subCommand == null || !canUse(sender, subCommand)) {
            return List.of();
        }
        if (args[0].equalsIgnoreCase("data") || args[0].equalsIgnoreCase("dataset")) {
            MlCommand ml = findMl();
            if (ml != null) {
                return ml.completeDataCommand(sender, Arrays.copyOfRange(args, 1, args.length));
            }
        }
        return subCommand.complete(sender, Arrays.copyOfRange(args, 1, args.length));
    }

    private MlCommand findMl() {
        for (SubCommand sc : subCommands) {
            if (sc instanceof MlCommand ml) {
                return ml;
            }
        }
        return null;
    }

    private SubCommand find(String input) {
        for (SubCommand subCommand : subCommands) {
            if (subCommand.matches(input)) {
                return subCommand;
            }
        }
        return null;
    }

}
