package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Locale;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.util.network.ApiClient.ModelChoice;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;

public final class MlCommand extends SubCommand {
    private static final List<String> TYPES = List.of("default", "aim", "hits", "crystal", "sentinel", "both", "all");
    private final DataCommand aim;
    private final HitsDataCommand hits;
    private final CrystalDataCommand crystal;
    private final SentinelDataCommand sentinel;
    private String type;

    public MlCommand(OculusAI plugin) {
        super(plugin, "ml", List.of("dataset", "data"), null,
                "/ai ml <data|aim|hits|datatype|change> ...", "Record training data or switch aim models.", false);
        aim = new DataCommand(plugin);
        hits = new HitsDataCommand(plugin);
        crystal = new CrystalDataCommand(plugin);
        sentinel = new SentinelDataCommand(plugin);
        type = plugin.getConfig().getString("ml.datatype", "default");
        if (!TYPES.contains(type)) {
            type = "default";
        }
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (canUseDatasets(sender)) {
                reply(sender, "<white>Usage: <accent>/ai ml data|aim|hits add|collect|stop|rem|list");
                reply(sender, "<white>Dataset: <accent>/ai ml datatype default|aim|hits|crystal|sentinel|both|all");
            }
            reply(sender, "<white>Model: <accent>/ai ml change [model]");
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        if (action.equals("change")) {
            changeModel(sender, rest);
            return;
        }
        if (!canUseDatasets(sender)) {
            reply(sender, "<white>Usage: <accent>/ai ml change [model]");
            return;
        }
        if (action.equals("datatype")) {
            if (rest.length == 1 && TYPES.contains(rest[0].toLowerCase(Locale.ROOT))) {
                type = rest[0].toLowerCase(Locale.ROOT);
                plugin.getConfig().set("ml.datatype", type);
                plugin.saveConfig();
            } else if (rest.length != 0) {
                reply(sender, "<white>Usage: <accent>/ai ml datatype default|aim|hits|crystal|sentinel|both|all");
                return;
            }
            reply(sender, "<white>Dataset type: <accent>" + type);
            return;
        }
        if (action.equals("data") || action.equals("default") || action.equals("aim")
                || action.equals("hits") || action.equals("crystal") || action.equals("sentinel")) {
            String selected = action.equals("data") ? type : action;
            if (rest.length == 0) {
                reply(sender, "<white>Usage: <accent>/ai ml " + action + " add|collect|stop|rem|list");
                return;
            }
            if ((selected.equals("crystal") || selected.equals("sentinel") || selected.equals("hits"))
                    && rest[0].equalsIgnoreCase("delete")) {
                reply(sender, "<white>Deleting stored sessions is available in the dashboard.");
                return;
            }
            boolean runAim = selected.equals("default") || selected.equals("aim")
                    || selected.equals("both") || selected.equals("all");
            boolean runHits = selected.equals("hits") || selected.equals("all");
            boolean runCrystal = selected.equals("crystal") || selected.equals("both") || selected.equals("all");
            boolean runSentinel = selected.equals("sentinel") || selected.equals("all");
            if (runAim) {
                aim.execute(sender, rest);
            }
            if (runHits && !rest[0].equalsIgnoreCase("delete")) {
                hits.execute(sender, rest);
            }
            if (runCrystal && !rest[0].equalsIgnoreCase("delete")) {
                crystal.execute(sender, rest);
            }
            if (runSentinel && !rest[0].equalsIgnoreCase("delete")) {
                sentinel.execute(sender, rest);
            }
            return;
        }
        reply(sender, "<white>Usage: <accent>/ai ml data|datatype|change");
    }

    private boolean canUseDatasets(CommandSender sender) {
        return plugin.api().datasetAccess() && (sender instanceof ConsoleCommandSender
                || (sender.hasPermission("oculusai.command") && sender.hasPermission("oculusai.data")));
    }

    private void changeModel(CommandSender sender, String[] args) {
        List<ModelChoice> choices = plugin.api().allowedModels();
        if (args.length == 1 && !(sender instanceof ConsoleCommandSender)
                && !sender.hasPermission("oculusai.command")) {
            replyKey(sender, "command.no-permission");
            return;
        }
        if (args.length == 1) {
            for (ModelChoice choice : choices) {
                if (!choice.command().equalsIgnoreCase(args[0])) {
                    continue;
                }
                if (!choice.allowed()) {
                    reply(sender, "<white>This model is locked by the server plan.");
                    return;
                }
                if (choice.id().equals(plugin.api().activeModelChoice())) {
                    reply(sender, "<white>Already active: <accent>" + choice.command());
                    return;
                }
                plugin.api().changeModel(choice).whenComplete((ok, failure) ->
                        plugin.mainThread().run(() -> {
                            if (failure != null || !Boolean.TRUE.equals(ok)) {
                                reply(sender, "<white>Model change rejected by the service.");
                                return;
                            }
                            reply(sender, "<white>Active model: <accent>" + choice.command());
                        }));
                return;
            }
        }
        String active = choices.stream().filter(choice -> choice.id().equals(plugin.api().activeModelChoice()))
                .map(ModelChoice::command).findFirst().orElse("—");
        String available = String.join(", ", choices.stream().map(ModelChoice::command).toList());
        reply(sender, "<white>Active: <accent>" + active + "<white>. Allowed: <accent>"
                + (available.isEmpty() ? "—" : available));
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return filter(canUseDatasets(sender) ? List.of("data", "aim", "hits", "datatype", "change")
                    : List.of("change"), args[0]);
        }
        if (args.length < 2) {
            return List.of();
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        if (action.equals("change")) {
            return args.length == 2
                    ? filter(plugin.api().allowedModels().stream().map(ModelChoice::command).toList(), args[1])
                    : List.of();
        }
        if (!canUseDatasets(sender)) {
            return List.of();
        }
        if (action.equals("datatype")) {
            return args.length == 2 ? filter(TYPES, args[1]) : List.of();
        }
        if (!List.of("data", "default", "aim", "hits", "crystal", "sentinel").contains(action)) {
            return List.of();
        }
        String mode = action.equals("data") ? type : action;
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        Set<String> choices = new LinkedHashSet<>();
        if (mode.equals("default") || mode.equals("aim") || mode.equals("both") || mode.equals("all")) {
            choices.addAll(aim.complete(sender, rest));
        }
        if (mode.equals("hits") || mode.equals("all")) {
            choices.addAll(hits.complete(sender, rest));
        }
        if (mode.equals("crystal") || mode.equals("both") || mode.equals("all")) {
            choices.addAll(crystal.complete(sender, rest));
        }
        if (mode.equals("sentinel") || mode.equals("all")) {
            choices.addAll(sentinel.complete(sender, rest));
        }
        return List.copyOf(choices);
    }

    private static List<String> filter(List<String> options, String typed) {
        String lower = typed.toLowerCase(Locale.ROOT);
        return options.stream()
                .filter(option -> option.startsWith(lower))
                .toList();
    }
}
