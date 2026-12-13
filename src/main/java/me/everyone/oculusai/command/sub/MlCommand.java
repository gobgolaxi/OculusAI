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
    private static final List<String> TYPES = List.of("killaura", "aimassist", "triggerbot", "sentinel", "crystal");
    private final DataCommand aim;
    private final CrystalDataCommand crystal;
    private final SentinelDataCommand sentinel;
    private String type;

    private static String normalizeType(String raw) {
        if (raw == null) return "killaura";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "all", "killaura" -> "killaura";
            case "aim", "aimassist" -> "aimassist";
            case "trigger", "triggerbot" -> "triggerbot";
            case "crystal" -> "crystal";
            case "sentinel" -> "sentinel";
            default -> TYPES.contains(lower) ? lower : "killaura";
        };
    }

    public MlCommand(OculusAI plugin) {
        super(plugin, "ml", List.of("dataset", "data"), null,
                "/ai ml <data|datatype|change> ...", "Record training data or switch aim models.", false);
        aim = new DataCommand(plugin);
        crystal = new CrystalDataCommand(plugin);
        sentinel = new SentinelDataCommand(plugin);
        type = normalizeType(plugin.getConfig().getString("ml.datatype", "killaura"));
        applyCaptureType(type);
    }

    private void applyCaptureType(String selected) {
        me.everyone.oculusai.util.storage.DatasetStore.setTriggerCaptureMode(
                selected.equals("triggerbot") || selected.equals("killaura"));
        me.everyone.oculusai.util.storage.DatasetStore.setCaptureSubtype(selected);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (hasDatasetPermission(sender)) {
                reply(sender, "<white>Usage: <accent>/ai ml data add|collect|stop|rem|list");
                reply(sender, "<white>Dataset: <accent>/ai ml datatype killaura|aimassist|triggerbot|sentinel|crystal");
            }
            if (canChangeModel(sender)) {
                reply(sender, "<white>Model: <accent>/ai ml change [model]");
            }
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        if (action.equals("change")) {
            changeModel(sender, rest);
            return;
        }
        if (!hasDatasetPermission(sender)) {
            reply(sender, "<white>Dataset commands require <accent>oculusai.data<white>, <accent>oculusai.admin<white>, or OP.");
            return;
        }
        if (action.equals("datatype")) {
            if (rest.length == 1) {
                String candidate = rest[0].toLowerCase(Locale.ROOT);
                if (!TYPES.contains(candidate) && !candidate.equals("all") && !candidate.equals("aim") && !candidate.equals("trigger")) {
                    reply(sender, "<white>Usage: <accent>/ai ml datatype killaura|aimassist|triggerbot|sentinel|crystal");
                    return;
                }
                type = normalizeType(candidate);
                plugin.getConfig().set("ml.datatype", type);
                plugin.saveConfig();
                applyCaptureType(type);
            } else if (rest.length != 0) {
                reply(sender, "<white>Usage: <accent>/ai ml datatype killaura|aimassist|triggerbot|sentinel|crystal");
                return;
            }
            reply(sender, "<white>Dataset type: <accent>" + type);
            return;
        }
        if (action.equals("data")) {
            String selected = type;
            if (rest.length == 0) {
                reply(sender, "<white>Usage: <accent>/ai ml data add|collect|stop|rem|list");
                return;
            }
            if ((selected.equals("crystal") || selected.equals("sentinel"))
                    && rest[0].equalsIgnoreCase("delete")) {
                reply(sender, "<white>Deleting stored sessions is available in the dashboard.");
                return;
            }
            boolean runAim = selected.equals("killaura") || selected.equals("aimassist") || selected.equals("triggerbot");
            boolean runCrystal = selected.equals("crystal") || selected.equals("killaura");
            boolean runSentinel = selected.equals("sentinel") || selected.equals("killaura");
            applyCaptureType(selected);
            if (runAim) {
                aim.execute(sender, rest);
            }
            if (runCrystal && !rest[0].equalsIgnoreCase("delete")) {
                crystal.execute(sender, rest);
            }
            if (runSentinel && !rest[0].equalsIgnoreCase("delete")) {
                sentinel.execute(sender, rest);
            }
            return;
        }
        reply(sender, "<white>Usage: <accent>/ai ml data|datatype" + (canChangeModel(sender) ? "|change" : ""));
    }

    private boolean hasDatasetPermission(CommandSender sender) {
        return sender instanceof ConsoleCommandSender
                || sender.isOp() || sender.hasPermission("oculusai.admin")
                || sender.hasPermission("oculusai.data");
    }

    private boolean canChangeModel(CommandSender sender) {
        return sender instanceof ConsoleCommandSender || sender.hasPermission("oculusai.admin");
    }

    private void changeModel(CommandSender sender, String[] args) {
        if (!canChangeModel(sender)) {
            replyKey(sender, "command.no-permission");
            return;
        }
        List<ModelChoice> choices = plugin.api().allowedModels();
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
            Set<String> actions = new LinkedHashSet<>();
            if (hasDatasetPermission(sender)) actions.addAll(List.of("data", "datatype"));
            if (canChangeModel(sender)) actions.add("change");
            return filter(List.copyOf(actions), args[0]);
        }
        if (args.length < 2) {
            return List.of();
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        if (action.equals("change")) {
            return canChangeModel(sender) && args.length == 2
                    ? filter(plugin.api().allowedModels().stream().map(ModelChoice::command).toList(), args[1])
                    : List.of();
        }
        if (!hasDatasetPermission(sender)) {
            return List.of();
        }
        if (action.equals("datatype")) {
            return args.length == 2 ? filter(TYPES, args[1]) : List.of();
        }
        if (!action.equals("data")) {
            return List.of();
        }
        String mode = type;
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        Set<String> choices = new LinkedHashSet<>();
        if (mode.equals("aim") || mode.equals("trigger") || mode.equals("all")) {
            choices.addAll(aim.complete(sender, rest));
        }
        if (mode.equals("crystal") || mode.equals("all")) {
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
