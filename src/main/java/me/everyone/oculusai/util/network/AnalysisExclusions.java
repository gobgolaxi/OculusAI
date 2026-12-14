package me.everyone.oculusai.util.network;

import com.google.gson.JsonObject;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

final class AnalysisExclusions {

    private record Rule(String world, String region) {}

    private volatile List<Rule> rules = List.of();

    void update(JsonObject settings) {
        if (!settings.has("analysis_exclusions")) {
            return;
        }
        List<Rule> loaded = new ArrayList<>();
        settings.getAsJsonArray("analysis_exclusions").forEach(element -> {
            if (!element.isJsonObject()) {
                return;
            }
            JsonObject item = element.getAsJsonObject();
            String world = item.has("world") ? item.get("world").getAsString().trim() : "";
            String region = item.has("region") ? item.get("region").getAsString().trim() : "";
            if (!world.isBlank()) {
                loaded.add(new Rule(world, region));
            }
        });
        rules = List.copyOf(loaded);
    }

    boolean matches(Player player) {
        String world = player.getWorld().getName();
        for (Rule exclusion : rules) {
            if (!exclusion.world().equalsIgnoreCase(world)) {
                continue;
            }
            if (exclusion.region().isBlank() || inWorldGuardRegion(player, exclusion.region())) {
                return true;
            }
        }
        return false;
    }

    private boolean inWorldGuardRegion(Player player, String wanted) {
        if (org.bukkit.Bukkit.getPluginManager().getPlugin("WorldGuard") == null) {
            return false;
        }
        try {
            Object worldGuard = Class.forName("com.sk89q.worldguard.WorldGuard")
                    .getMethod("getInstance").invoke(null);
            Object platform = worldGuard.getClass().getMethod("getPlatform").invoke(worldGuard);
            Object container = platform.getClass().getMethod("getRegionContainer").invoke(platform);
            Object manager = container.getClass().getMethod("get", World.class)
                    .invoke(container, player.getWorld());
            if (manager == null) {
                return false;
            }
            Object vector = Class.forName("com.sk89q.worldedit.bukkit.BukkitAdapter")
                    .getMethod("asBlockVector", Location.class)
                    .invoke(null, player.getLocation());
            Object set = manager.getClass().getMethod("getApplicableRegions", vector.getClass())
                    .invoke(manager, vector);
            Method iterator = set.getClass().getMethod("iterator");
            Object it = iterator.invoke(set);
            while ((Boolean) it.getClass().getMethod("hasNext").invoke(it)) {
                Object region = it.getClass().getMethod("next").invoke(it);
                String id = (String) region.getClass().getMethod("getId").invoke(region);
                if (id.equalsIgnoreCase(wanted)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
