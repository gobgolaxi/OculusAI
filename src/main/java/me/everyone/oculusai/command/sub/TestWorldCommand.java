package me.everyone.oculusai.command.sub;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.SubCommand;
import org.bukkit.Difficulty;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.WorldType;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class TestWorldCommand extends SubCommand {

    private static final String FLAT_WORLD_NAME = "oculusai_flat";

    public TestWorldCommand(OculusAI plugin) {
        super(plugin, "testworld", List.of("tw", "world"), "oculusai.command",
                "/ai testworld <arena|flat>", "Teleport to test arena or buildable flat world", true);
    }

    @Override
    public List<String> complete(CommandSender sender, String[] args) {
        if (args.length == 1) {
            String p = args[0].toLowerCase(Locale.ROOT);
            return List.of("arena", "flat").stream()
                    .filter(opt -> opt.startsWith(p))
                    .toList();
        }
        return List.of();
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        Player player = (Player) sender;
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());

        if (args.length < 1) {
            reply(player, ru
                    ? "<gray>Использование: <white>/ai testworld <arena|flat>"
                    : "<gray>Usage: <white>/ai testworld <arena|flat>");
            return;
        }

        String choice = args[0].toLowerCase(Locale.ROOT);
        if ("arena".equals(choice)) {
            World arena = plugin.getServer().getWorld(plugin.config().testServerWorld());
            if (arena == null && !plugin.getServer().getWorlds().isEmpty()) {
                arena = plugin.getServer().getWorlds().get(0);
            }
            if (arena == null) {
                reply(player, ru ? "<red>Мир арены не найден." : "<red>Arena world not found.");
                return;
            }
            Location spawn = arena.getSpawnLocation().clone().add(0.5D, 0.2D, 0.5D);
            plugin.platform().onEntity(player, () -> {
                player.teleport(spawn);
                reply(player, ru
                        ? "<white>Телепорт на арену (<gray>" + spawn.getWorld().getName() + "<white>)."
                        : "<white>Teleported to arena (<gray>" + spawn.getWorld().getName() + "<white>).");
            });
            return;
        }

        if ("flat".equals(choice)) {
            if (plugin.platform().folia()) {
                reply(player, ru
                        ? "<red>Создание плоского мира недоступно на Folia."
                        : "<red>Dynamic flat world creation is not supported on Folia.");
                return;
            }
            World flat = plugin.getServer().getWorld(FLAT_WORLD_NAME);
            if (flat == null) {
                reply(player, ru
                        ? "<gray>Создаю плоский тестовый мир <white>" + FLAT_WORLD_NAME + "<gray>..."
                        : "<gray>Creating flat test world <white>" + FLAT_WORLD_NAME + "<gray>...");
                flat = new WorldCreator(FLAT_WORLD_NAME)
                        .type(WorldType.FLAT)
                        .environment(World.Environment.NORMAL)
                        .generateStructures(false)
                        .createWorld();
                if (flat != null) {
                    flat.setDifficulty(Difficulty.PEACEFUL);
                    flat.setTime(6000L);
                    flat.setStorm(false);
                    flat.setThundering(false);
                    flat.setSpawnFlags(false, false);
                }
            }
            if (flat == null) {
                reply(player, ru
                        ? "<red>Не удалось создать плоский мир."
                        : "<red>Failed to create flat world.");
                return;
            }
            int y = flat.getHighestBlockYAt(0, 0) + 1;
            Location dest = new Location(flat, 0.5D, y, 0.5D, 0.0F, 0.0F);
            player.teleport(dest);
            reply(player, ru
                    ? "<white>Телепорт в плоский мир (<gray>" + FLAT_WORLD_NAME + "<white>) — можно ставить и ломать блоки."
                    : "<white>Teleported to flat world (<gray>" + FLAT_WORLD_NAME + "<white>) — building and breaking enabled.");
            return;
        }

        reply(player, ru
                ? "<gray>Выбери <white>arena<gray> или <white>flat<gray>: <white>/ai testworld <arena|flat>"
                : "<gray>Choose <white>arena<gray> or <white>flat<gray>: <white>/ai testworld <arena|flat>");
    }
}
