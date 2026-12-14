package me.everyone.oculusai.command;

import me.everyone.oculusai.util.core.Service;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.command.sub.AboutCommand;
import me.everyone.oculusai.command.sub.BypassCommand;
import me.everyone.oculusai.command.sub.ConnectCommand;
import me.everyone.oculusai.command.sub.MlCommand;
import me.everyone.oculusai.command.sub.HistoryCommand;
import me.everyone.oculusai.command.sub.MenuCommand;
import me.everyone.oculusai.command.sub.ModCommand;
import me.everyone.oculusai.command.sub.MonitorCommand;
import me.everyone.oculusai.command.sub.NpcCommand;
import me.everyone.oculusai.command.sub.ProbCommand;
import me.everyone.oculusai.command.sub.ProfileCommand;
import me.everyone.oculusai.command.sub.PunishCommand;
import me.everyone.oculusai.command.sub.ReloadCommand;
import me.everyone.oculusai.command.sub.SentinelCommand;
import me.everyone.oculusai.command.sub.TestWorldCommand;
import me.everyone.oculusai.command.sub.UpdateCommand;
import me.everyone.oculusai.command.sub.VerboseCommand;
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
        subCommands.add(new AboutCommand(plugin));
        subCommands.add(new HistoryCommand(plugin));
        subCommands.add(new ProbCommand(plugin));
        subCommands.add(new VerboseCommand(plugin));
        subCommands.add(new me.everyone.oculusai.command.sub.AlertToggleCommand(plugin, false));
        subCommands.add(new me.everyone.oculusai.command.sub.AlertToggleCommand(plugin, true));
        subCommands.add(new BypassCommand(plugin));
        subCommands.add(new MonitorCommand(plugin));
        subCommands.add(new ProfileCommand(plugin));
        subCommands.add(PunishCommand.kick(plugin));
        subCommands.add(PunishCommand.ban(plugin));
        subCommands.add(new MlCommand(plugin));
        subCommands.add(new ModCommand(plugin));
        subCommands.add(new SentinelCommand(plugin));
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

    private static boolean allowed(CommandSender sender, String permission) {
        return sender instanceof ConsoleCommandSender
                || sender.isOp()
                || sender.hasPermission("oculusai.admin")
                || sender.hasPermission(permission);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!plugin.isEnabled()) {
            return true;
        }
        boolean hasCommand = allowed(sender, "oculusai.command");
        boolean hasMenu = allowed(sender, "oculusai.menu");
        if (args.length == 0) {
            if (!hasCommand && !hasMenu) {
                sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.no-permission"));
                return true;
            }
            SubCommand menu = find("menu");
            if (menu.permission() != null && !allowed(sender, menu.permission())) {
                sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.no-permission"));
                return true;
            }
            if (menu.playerOnly() && !(sender instanceof Player)) {
                sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.players-only"));
                return true;
            }
            menu.execute(sender, new String[0]);
            return true;
        }

        SubCommand subCommand = find(args[0]);
        if (!hasCommand
                && !allowed(sender, "oculusai.mod")
                && !(subCommand instanceof MlCommand)
                && !(subCommand instanceof SentinelCommand && allowed(sender, "oculusai.data"))
                && !(subCommand instanceof MenuCommand && hasMenu)) {
            sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.no-permission"));
            return true;
        }
        if (subCommand == null) {
            sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.unknown",
                    Map.of("label", label)));
            return true;
        }
        if (subCommand.permission() != null && !allowed(sender, subCommand.permission())) {
            sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.no-permission"));
            return true;
        }
        if (subCommand.playerOnly() && !(sender instanceof Player)) {
            sender.sendMessage(plugin.config().prefix() + plugin.lang().text("command.players-only"));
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
        boolean fullAccess = allowed(sender, "oculusai.command");
        boolean hasMenu = allowed(sender, "oculusai.menu");
        if (args.length <= 1) {
            String partial = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
            List<String> names = new ArrayList<>();
            for (SubCommand subCommand : subCommands) {
                if (!fullAccess
                        && !(subCommand instanceof MlCommand)
                        && !(subCommand instanceof SentinelCommand && allowed(sender, "oculusai.data"))
                        && !(subCommand instanceof MenuCommand && hasMenu)) {
                    continue;
                }
                if (subCommand.permission() != null && !allowed(sender, subCommand.permission())) {
                    continue;
                }
                if (subCommand.name().startsWith(partial)) {
                    names.add(subCommand.name());
                }
            }
            return names;
        }

        SubCommand subCommand = find(args[0]);
        if (subCommand == null
                || (!fullAccess && !(subCommand instanceof MlCommand)
                    && !(subCommand instanceof SentinelCommand && allowed(sender, "oculusai.data"))
                    && !(subCommand instanceof MenuCommand && hasMenu))
                || (subCommand.permission() != null && !allowed(sender, subCommand.permission()))) {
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
