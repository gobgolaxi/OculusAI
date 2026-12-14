package me.everyone.oculusai.command.sub;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.player.PlayerData;
import me.everyone.oculusai.util.storage.ModNotesStore.NoteEntry;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class ModCommand extends SubCommand {

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());

    public ModCommand(OculusAI plugin) {
        super(plugin, "mod", List.of("m"), "oculusai.mod",
                "/ai mod <top|spec|sel|pvps|note>", "Moderator toolkit (suspects, spectate, focus, pvps, notes).", false);
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            sendUsage(sender);
            return;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        switch (action) {
            case "top" -> handleTop(sender, rest);
            case "spec", "watch" -> handleSpec(sender, rest);
            case "sel", "select", "focus" -> handleSel(sender, rest);
            case "pvps", "pvp", "fights" -> handlePvps(sender);
            case "pvptp" -> handlePvpTp(sender, rest);
            case "note", "notes" -> handleNote(sender, rest);
            default -> sendUsage(sender);
        }
    }

    private void sendUsage(CommandSender sender) {
        reply(sender, "<white>Модерация:");
        reply(sender, "<accent>/ai mod top [N] <gray>— топ подозрительных игроков");
        reply(sender, "<accent>/ai mod spec [ник] <gray>— наблюдение (BossBar + хотбар)");
        reply(sender, "<accent>/ai mod sel &lt;ник|list|off&gt; <gray>— выделить игрока (Glow + live-телеметрия)");
        reply(sender, "<accent>/ai mod pvps <gray>— активные PvP-зоны и телепорт к схваткам");
        reply(sender, "<accent>/ai mod note &lt;ник&gt; &lt;текст&gt; <gray>— сохранить заметку");
        reply(sender, "<accent>/ai mod note list [ник] <gray>— список заметок");
    }

    private void handleTop(CommandSender sender, String[] args) {
        int limit = 10;
        if (args.length >= 1) {
            try {
                limit = Math.max(1, Math.min(25, Integer.parseInt(args[0])));
            } catch (NumberFormatException ignored) {
            }
        }
        var exclude = sender instanceof Player p ? p.getUniqueId() : null;
        List<PlayerData> top = plugin.mod().topSuspects(limit, exclude);
        if (top.isEmpty()) {
            reply(sender, "<gray>Нет активных игроков для отображения.");
            return;
        }
        reply(sender, "<white>Топ подозрительных игроков (" + top.size() + "):");
        double maxBuf = Math.max(1.0, plugin.config().bufferMax());
        for (int i = 0; i < top.size(); i++) {
            PlayerData d = top.get(i);
            String score = d.windowsAnalysed() > 0
                    ? Msg.probability(d.displayProbability(!plugin.detection().mathEnabled()))
                    : "—";
            String buf = Msg.round(d.buffer(), 1) + "/" + Msg.round(maxBuf, 0);
            var sent = d.sentinelVerdict();
            String sentTag = sent != null ? " <dark_gray>| <gray>Sentinel: <white>" + sent.label() : "";
            String selTag = plugin.mod().isFocused(d.uuid()) ? " <light_purple>[SEL]" : "";
            String line = "<gray>" + (i + 1) + ". <white><b>" + d.name() + "</b>" + selTag
                    + " <dark_gray>| <gray>Score: <accent>" + score
                    + " <dark_gray>| <gray>Buf: <yellow>" + buf
                    + sentTag
                    + " <click:run_command:'/ai mod spec " + d.name() + "'><hover:show_text:'Наблюдать'><green>[Спек]</hover></click>"
                    + " <click:run_command:'/ai mod sel " + d.name() + "'><hover:show_text:'Выделить для точного наблюдения'><light_purple>[Выделить]</hover></click>"
                    + " <click:run_command:'/ai player " + d.name() + "'><hover:show_text:'Профиль'><aqua>[Профиль]</hover></click>";
            sendRaw(sender, line);
        }
    }

    private void handleSpec(CommandSender sender, String[] args) {
        if (!(sender instanceof Player mod)) {
            replyKey(sender, "command.players-only");
            return;
        }
        if (args.length == 0) {
            if (plugin.mod().isSpectating(mod.getUniqueId())) {
                plugin.mod().stopSpec(mod, true);
                return;
            }
            List<PlayerData> top = plugin.mod().topSuspects(1, mod.getUniqueId());
            if (top.isEmpty()) {
                reply(sender, "<gray>Нет других игроков онлайн для наблюдения.");
                return;
            }
            Player target = top.get(0).player();
            plugin.mod().startSpec(mod, target);
            reply(sender, "<white>Наблюдение за <accent>" + target.getName()
                    + "<white>. Хотбар активен (ПКМ по слотам).");
            return;
        }
        if (args[0].equalsIgnoreCase("off") || args[0].equalsIgnoreCase("exit") || args[0].equalsIgnoreCase("stop")) {
            if (!plugin.mod().stopSpec(mod, true)) {
                reply(sender, "<gray>Вы не находитесь в режиме наблюдения.");
            }
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            PlayerData byName = plugin.data().byName(args[0]);
            target = byName != null ? byName.player() : null;
        }
        if (target == null || !target.isOnline()) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        if (target.getUniqueId().equals(mod.getUniqueId())) {
            reply(sender, "<gray>Нельзя наблюдать за самим собой.");
            return;
        }
        plugin.mod().startSpec(mod, target);
        reply(sender, "<white>Наблюдение за <accent>" + target.getName()
                + "<white>. Хотбар активен (ПКМ по слотам).");
    }

    private void handleSel(CommandSender sender, String[] args) {
        if (!(sender instanceof Player mod)) {
            replyKey(sender, "command.players-only");
            return;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            List<Player> selected = plugin.mod().selectedTargetsFor(mod.getUniqueId());
            if (selected.isEmpty()) {
                reply(sender, "<gray>У вас нет выделенных игроков. Используйте <accent>/ai mod sel &lt;ник&gt;<gray>.");
                return;
            }
            reply(sender, "<white>Выделенные игроки (" + selected.size() + "):");
            for (Player target : selected) {
                PlayerData pd = plugin.data().get(target);
                String score = (pd != null && pd.windowsAnalysed() > 0)
                        ? Msg.probability(pd.displayProbability(!plugin.detection().mathEnabled()))
                        : "—";
                sendRaw(sender, " <light_purple>• <white>" + target.getName()
                        + " <dark_gray>| <gray>Aim: <accent>" + score
                        + " <click:run_command:'/ai mod spec " + target.getName() + "'><green>[Спек]</click>"
                        + " <click:run_command:'/ai mod sel " + target.getName() + "'><red>[Снять]</click>");
            }
            return;
        }
        if (args[0].equalsIgnoreCase("off") || args[0].equalsIgnoreCase("clear") || args[0].equalsIgnoreCase("stop")) {
            int removed = plugin.mod().clearSelection(mod.getUniqueId());
            reply(sender, removed > 0
                    ? "<white>Выделение снято (" + removed + ")."
                    : "<gray>Активных выделений не было.");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            PlayerData byName = plugin.data().byName(args[0]);
            target = byName != null ? byName.player() : null;
        }
        if (target == null || !target.isOnline()) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        boolean enabled = plugin.mod().toggleSelect(mod, target);
        if (enabled) {
            reply(sender, "<light_purple>[SEL] <white>Игрок <accent>" + target.getName()
                    + " <white>выделен: свечение (Glow), точный замер мира каждый тик, частый анализ Aim/Sentinel и live-телеметрия.");
        } else {
            reply(sender, "<white>Выделение с игрока <accent>" + target.getName() + "<white> снято.");
        }
    }

    private void handlePvps(CommandSender sender) {
        var exclude = sender instanceof Player p ? p.getUniqueId() : null;
        var hotspots = plugin.mod().activePvpHotspots(exclude);
        if (hotspots.isEmpty()) {
            reply(sender, "<gray>Сейчас активных PvP-схваток не обнаружено.");
            return;
        }
        reply(sender, "<white>Активные PvP-зоны сейчас (<accent>" + hotspots.size() + "<white>):");
        int limit = Math.min(10, hotspots.size());
        for (int i = 0; i < limit; i++) {
            var spot = hotspots.get(i);
            Player suspect = spot.mostSuspicious();
            StringBuilder names = new StringBuilder();
            int shownNames = Math.min(4, spot.players().size());
            for (int j = 0; j < shownNames; j++) {
                if (j > 0) names.append(", ");
                names.append(spot.players().get(j).getName());
            }
            if (spot.players().size() > shownNames) {
                names.append(" +").append(spot.players().size() - shownNames);
            }
            String coords = (int) Math.round(spot.center().getX()) + ", "
                    + (int) Math.round(spot.center().getY()) + ", "
                    + (int) Math.round(spot.center().getZ());
            String scoreStr = spot.maxScore() > 0.0D
                    ? String.format("%.0f%%", spot.maxScore() * 100.0D)
                    : "—";
            String line = "<gray>" + (i + 1) + ". <white><b>" + spot.players().size() + " чел.</b>"
                    + " <dark_gray>| <gray>" + spot.worldName() + " <accent>(" + coords + ")"
                    + " <dark_gray>| <gray>Пик: <white>" + suspect.getName()
                    + " <dark_gray>(<accent>" + scoreStr + "<dark_gray>)"
                    + " <gray>[" + names + "]"
                    + "  <click:run_command:'/ai mod pvptp " + suspect.getName() + "'>"
                    + "<hover:show_text:'Телепортироваться к PvP и выделить " + suspect.getName() + " (Glow)'>"
                    + "<green><b>[Teleport]</b></hover></click>";
            sendRaw(sender, line);
        }
    }

    private void handlePvpTp(CommandSender sender, String[] args) {
        if (!(sender instanceof Player mod)) {
            replyKey(sender, "command.players-only");
            return;
        }
        if (args.length == 0) {
            reply(sender, "<gray>Укажите игрока: <accent>/ai mod pvptp <ник>");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || !target.isOnline()) {
            replyKey(sender, "shared.player-offline");
            return;
        }
        plugin.mod().selectTarget(mod, target);
        if (plugin.mod().isSpectating(mod.getUniqueId())) {
            plugin.mod().startSpec(mod, target);
        } else {
            plugin.platform().teleport(mod, target.getLocation(), null);
        }
        reply(sender, "<light_purple>[SEL] <white>Телепорт к PvP-схватке. Самый подозрительный игрок <accent>"
                + target.getName() + " <white>выделен (Glow + live-телеметрия).");
    }

    private void handleNote(CommandSender sender, String[] args) {
        if (plugin.modNotes() == null) {
            reply(sender, "<red>Хранилище заметок ещё не инициализировано.");
            return;
        }
        if (args.length == 0) {
            reply(sender, "<white>Использование: <accent>/ai mod note &lt;ник&gt; &lt;текст&gt; <gray>| <accent>/ai mod note list [ник]");
            return;
        }
        if (args[0].equalsIgnoreCase("list")) {
            String targetFilter = args.length >= 2 ? args[1] : null;
            List<NoteEntry> list = targetFilter == null
                    ? plugin.modNotes().listAll(15)
                    : plugin.modNotes().forTarget(targetFilter, 15);
            if (list.isEmpty()) {
                reply(sender, targetFilter == null
                        ? "<gray>Заметок пока нет."
                        : "<gray>Для игрока <white>" + targetFilter + "<gray> заметок нет.");
                return;
            }
            reply(sender, targetFilter == null
                    ? "<white>Последние заметки (" + list.size() + " из " + plugin.modNotes().count() + "):"
                    : "<white>Заметки по <accent>" + targetFilter + "<white> (" + list.size() + "):");
            for (NoteEntry n : list) {
                String ts = TIME_FMT.format(Instant.ofEpochMilli(n.createdAt()));
                String meta = n.score() > 0
                        ? String.format(" <dark_gray>[%.0f%% / %.1f]", n.score() * 100.0, n.buffer())
                        : "";
                sendRaw(sender, "<dark_gray>[" + ts + "] <accent>" + n.target()
                        + " <gray>(" + n.author() + "): <white>" + n.text() + meta);
            }
            return;
        }
        if (args[0].equalsIgnoreCase("clear") && args.length >= 2) {
            int removed = plugin.modNotes().clearTarget(args[1]);
            reply(sender, removed > 0
                    ? "<white>Удалено заметок для <accent>" + args[1] + "<white>: " + removed
                    : "<gray>Заметок для <white>" + args[1] + "<gray> не найдено.");
            return;
        }
        if (args.length < 2) {
            reply(sender, "<white>Использование: <accent>/ai mod note &lt;ник&gt; &lt;текст&gt;");
            return;
        }
        String targetName = args[0];
        String text = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
        if (text.isEmpty()) {
            reply(sender, "<gray>Текст заметки не может быть пустым.");
            return;
        }
        try {
            PlayerData td = plugin.data() != null ? plugin.data().byName(targetName) : null;
            String resolvedName = td != null && td.name() != null ? td.name() : targetName;
            String uuid = td != null && td.uuid() != null ? td.uuid().toString() : "";
            double rawScore = (td != null && td.windowsAnalysed() > 0 && plugin.detection() != null)
                    ? td.displayProbability(!plugin.detection().mathEnabled())
                    : 0.0;
            double score = Double.isFinite(rawScore) ? rawScore : 0.0;
            double rawBuf = td != null ? td.buffer() : 0.0;
            double buf = Double.isFinite(rawBuf) ? rawBuf : 0.0;
            String sent = (td != null && td.sentinelVerdict() != null) ? td.sentinelVerdict().label() : "";
            plugin.modNotes().add(resolvedName, uuid, sender.getName(), text, score, buf, sent);
            reply(sender, "<white>Заметка для <accent>" + resolvedName + "<white> сохранена: <gray>" + text);
        } catch (RuntimeException failure) {
            plugin.getLogger().log(java.util.logging.Level.WARNING, "Failed to add mod note", failure);
            reply(sender, "<red>Не удалось сохранить заметку: " + failure.getClass().getSimpleName());
        }
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            return filter(List.of("top", "spec", "sel", "pvps", "note"), args[0]);
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (action.equals("spec")) {
                List<String> opts = new ArrayList<>();
                opts.add("off");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    opts.add(p.getName());
                }
                return filter(opts, args[1]);
            }
            if (action.equals("sel") || action.equals("select") || action.equals("focus")) {
                List<String> opts = new ArrayList<>();
                opts.add("list");
                opts.add("off");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    opts.add(p.getName());
                }
                return filter(opts, args[1]);
            }
            if (action.equals("note")) {
                List<String> opts = new ArrayList<>();
                opts.add("list");
                opts.add("clear");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    opts.add(p.getName());
                }
                return filter(opts, args[1]);
            }
            if (action.equals("top")) {
                return filter(List.of("5", "10", "15"), args[1]);
            }
        }
        if (args.length == 3 && action.equals("note")
                && (args[1].equalsIgnoreCase("list") || args[1].equalsIgnoreCase("clear"))) {
            List<String> names = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) {
                names.add(p.getName());
            }
            return filter(names, args[2]);
        }
        return List.of();
    }

    private void sendRaw(CommandSender sender, String line) {
        sender.sendMessage(Msg.parse(accented(line)));
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(opt);
            }
        }
        return out;
    }
}
