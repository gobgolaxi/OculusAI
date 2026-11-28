package me.everyone.oculusai.npc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import me.everyone.oculusai.OculusAI;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Rotatable;
import org.bukkit.persistence.PersistentDataType;

/** A versioned training field built outside the original spawn area. */
final class CitadelArena {
    private static final int ORIGIN = 1024;
    private static final int RADIUS = 32;
    private static final int CRYSTAL_MIN_X = -29;
    private static final int CRYSTAL_MAX_X = -13;
    private static final int CRYSTAL_MIN_Z = 9;
    private static final int CRYSTAL_MAX_Z = 24;
    private static final Material WALL = Material.POLISHED_BLACKSTONE_BRICKS;
    private static final Material BORDER = Material.POLISHED_BLACKSTONE;

    private final OculusAI plugin;
    private final World world;
    private final int floor;
    private final NamespacedKey marker;

    CitadelArena(OculusAI plugin, World world) {
        this.plugin = plugin;
        this.world = world;
        this.floor = Math.min(world.getMaxHeight() - 12, world.getSpawnLocation().getBlockY() - 1);
        this.marker = new NamespacedKey(plugin, "citadel_layout_v1");
    }

    Location spawn() {
        return new Location(world, ORIGIN + 0.5D, floor + 1, ORIGIN + 27.5D, 180, 0);
    }

    boolean crystalBuildingArea(Location location) {
        return world.equals(location.getWorld()) && crystalFootprint(
                location.getBlockX() - ORIGIN, location.getBlockZ() - ORIGIN)
                && location.getBlockY() > floor && location.getBlockY() <= floor + 6;
    }

    private static boolean crystalFootprint(int x, int z) {
        return x >= CRYSTAL_MIN_X && x <= CRYSTAL_MAX_X
                && z >= CRYSTAL_MIN_Z && z <= CRYSTAL_MAX_Z;
    }

    void clearPracticeBlocks() {
        for (int cx = (ORIGIN + CRYSTAL_MIN_X) >> 4; cx <= (ORIGIN + CRYSTAL_MAX_X) >> 4; cx++) {
            for (int cz = (ORIGIN + CRYSTAL_MIN_Z) >> 4; cz <= (ORIGIN + CRYSTAL_MAX_Z) >> 4; cz++) {
                int startX = cx << 4;
                int startZ = cz << 4;
                plugin.platform().onRegion(new Location(world, startX, floor, startZ), () -> {
                    if (!world.isChunkLoaded(startX >> 4, startZ >> 4)) {
                        return;
                    }
                    for (int x = Math.max(startX, ORIGIN + CRYSTAL_MIN_X);
                         x <= Math.min(startX + 15, ORIGIN + CRYSTAL_MAX_X); x++) {
                        for (int z = Math.max(startZ, ORIGIN + CRYSTAL_MIN_Z);
                             z <= Math.min(startZ + 15, ORIGIN + CRYSTAL_MAX_Z); z++) {
                            for (int y = floor + 1; y <= floor + 6; y++) {
                                var block = world.getBlockAt(x, y, z);
                                if (block.getType() == Material.OBSIDIAN) {
                                    block.setType(Material.AIR, false);
                                }
                            }
                        }
                    }
                });
            }
        }
    }

    List<Location> stations() {
        return List.of(at(-16, -22, -90), at(-16, -5, -90),
                at(16, -22, 90), at(16, -5, 90));
    }

    private Location at(int x, int z, float yaw) {
        return new Location(world, ORIGIN + x + 0.5D, floor + 1, ORIGIN + z + 0.5D, yaw, 0);
    }

    CompletableFuture<Void> build() {
        List<CompletableFuture<Void>> sections = new ArrayList<>();
        for (int cx = (ORIGIN - RADIUS) >> 4; cx <= (ORIGIN + RADIUS) >> 4; cx++) {
            for (int cz = (ORIGIN - RADIUS) >> 4; cz <= (ORIGIN + RADIUS) >> 4; cz++) {
                if (plugin.platform().folia()) {
                    sections.add(world.getChunkAtAsync(cx, cz).thenCompose(this::buildOnRegion));
                } else {
                    buildChunk(world.getChunkAt(cx, cz));
                }
            }
        }
        return CompletableFuture.allOf(sections.toArray(CompletableFuture[]::new));
    }

    private CompletableFuture<Void> buildOnRegion(Chunk chunk) {
        CompletableFuture<Void> result = new CompletableFuture<>();
        Location location = new Location(world, chunk.getX() << 4, floor, chunk.getZ() << 4);
        plugin.platform().onRegion(location, () -> {
            try {
                buildChunk(chunk);
                result.complete(null);
            } catch (RuntimeException failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    private void buildChunk(Chunk chunk) {
        if (chunk.getPersistentDataContainer().has(marker, PersistentDataType.BYTE)) {
            return;
        }
        int minX = (chunk.getX() << 4) - ORIGIN;
        int minZ = (chunk.getZ() << 4) - ORIGIN;
        for (int x = Math.max(-RADIUS, minX); x <= Math.min(RADIUS, minX + 15); x++) {
            for (int z = Math.max(-RADIUS, minZ); z <= Math.min(RADIUS, minZ + 15); z++) {
                paintColumn(x, z);
            }
        }
        chunk.getPersistentDataContainer().set(marker, PersistentDataType.BYTE, (byte) 1);
    }

    private void paintColumn(int x, int z) {
        int ax = Math.abs(x);
        int az = Math.abs(z);
        boolean duel = ax <= 20 && z >= -28 && z <= 4;
        boolean crystal = crystalFootprint(x, z);
        boolean movement = x >= 13 && x <= 29 && z >= 9 && z <= 24;

        block(x, -1, z, BORDER);
        for (int y = 1; y <= 7; y++) {
            block(x, y, z, Material.AIR);
        }
        Material ground = ((x + z) & 3) == 0 ? Material.STONE_BRICKS : Material.SMOOTH_STONE;
        if (duel) {
            boolean rim = ax == 20 || z == -28 || z == 4;
            boolean cross = (ax == 0 && z >= -19 && z <= -5) || (z == -12 && ax <= 7);
            ground = rim ? BORDER : cross ? Material.GILDED_BLACKSTONE : Material.POLISHED_ANDESITE;
        } else if (crystal) {
            ground = (x == CRYSTAL_MIN_X || x == CRYSTAL_MAX_X
                    || z == CRYSTAL_MIN_Z || z == CRYSTAL_MAX_Z)
                    ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN;
        } else if (movement) {
            ground = (x == 13 || x == 29 || z == 9 || z == 24)
                    ? Material.DARK_PRISMARINE : Material.POLISHED_ANDESITE;
        } else if (ax <= 4) {
            ground = ax == 4 ? Material.GILDED_BLACKSTONE : Material.POLISHED_BLACKSTONE;
        }
        block(x, 0, z, ground);

        if (ax == RADIUS || az == RADIUS) {
            boolean tower = (ax == RADIUS && (z & 7) == 0) || (az == RADIUS && (x & 7) == 0);
            for (int y = 1; y <= (tower ? 5 : 3); y++) {
                block(x, y, z, tower ? Material.POLISHED_BASALT : WALL);
            }
            if (tower) {
                block(x, 6, z, Material.SOUL_LANTERN);
            }
        } else if ((ax == 6 && (z == 7 || z == 25)) || (ax == 22 && z == -26)) {
            block(x, 1, z, WALL);
            block(x, 2, z, Material.POLISHED_BASALT);
            block(x, 3, z, Material.SOUL_LANTERN);
        } else if (movement && x >= 17 && x <= 25 && z >= 12 && z <= 19) {
            int height = Math.min(3, 1 + (z - 12) / 2);
            for (int y = 1; y <= height; y++) {
                block(x, y, z, Material.POLISHED_BASALT);
            }
        } else if (movement && x >= 26 && x <= 27 && z >= 20 && z <= 22) {
            block(x, 1, z, WALL);
            block(x, 2, z, WALL);
        }

        if (x == 3 && z == 6) {
            sign(x, z, "DUEL COURT", "NPC / sword / crits");
        } else if (x == -21 && z == 26) {
            sign(x, z, "CRYSTAL LAB", "Obsidian floor");
        } else if (x == 21 && z == 26) {
            sign(x, z, "MOVEMENT LAB", "Steps / cover");
        }
    }

    private void block(int x, int y, int z, Material material) {
        world.getBlockAt(ORIGIN + x, floor + y, ORIGIN + z).setType(material, false);
    }

    private void sign(int x, int z, String title, String subtitle) {
        var block = world.getBlockAt(ORIGIN + x, floor + 1, ORIGIN + z);
        block.setType(Material.DARK_OAK_SIGN, false);
        Rotatable direction = (Rotatable) block.getBlockData();
        direction.setRotation(BlockFace.SOUTH);
        block.setBlockData(direction, false);
        if (block.getState() instanceof Sign sign) {
            sign.setLine(0, title);
            sign.setLine(2, subtitle);
            sign.update();
        }
    }
}
