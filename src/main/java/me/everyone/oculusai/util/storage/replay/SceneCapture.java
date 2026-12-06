package me.everyone.oculusai.util.storage.replay;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.lang.reflect.Method;
import org.bukkit.World;
import org.bukkit.block.Block;

final class SceneCapture {

    private static final Method MIN_HEIGHT = minHeightMethod();

    private SceneCapture() {
    }

    private static Method minHeightMethod() {
        try {
            return World.class.getMethod("getMinHeight");
        } catch (NoSuchMethodException older) {
            return null;
        }
    }

    static int minHeight(World world) {
        if (MIN_HEIGHT == null) {
            return 0;
        }
        try {
            return (int) MIN_HEIGHT.invoke(world);
        } catch (ReflectiveOperationException | ClassCastException unexpected) {
            return 0;
        }
    }

    private static final int MAX_BLOCKS = 250_000;

    static JsonObject terrain(World world, java.util.List<double[]> points, int radius) {
        return terrain(world, points, radius, null);
    }

    static JsonObject terrain(World world, java.util.List<double[]> points, int radius,
                              ChunkFilter readable) {
        if (points.isEmpty()) {
            return null;
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (double[] point : points) {
            minX = Math.min(minX, point[0]);
            minY = Math.min(minY, point[1]);
            minZ = Math.min(minZ, point[2]);
            maxX = Math.max(maxX, point[0]);
            maxY = Math.max(maxY, point[1]);
            maxZ = Math.max(maxZ, point[2]);
        }

        int floor = minHeight(world);
        int ceiling = world.getMaxHeight();
        int originX = (int) Math.floor(minX) - radius;
        int originZ = (int) Math.floor(minZ) - radius;
        int originY = Math.max(floor, (int) Math.floor(minY) - radius - 1);

        int sizeX = (int) Math.floor(maxX) + radius - originX + 1;
        int sizeY = Math.min(ceiling - originY, (int) Math.floor(maxY) + radius - originY + 2);
        int sizeZ = (int) Math.floor(maxZ) + radius - originZ + 1;
        sizeX = Math.max(1, sizeX);
        sizeY = Math.max(1, sizeY);
        sizeZ = Math.max(1, sizeZ);

        if ((long) sizeX * sizeY * sizeZ > MAX_BLOCKS) {
            double[] last = points.get(points.size() - 1);
            int side = Math.max(radius * 2 + 1, (int) Math.cbrt(MAX_BLOCKS));
            originX = (int) Math.floor(last[0]) - side / 2;
            originZ = (int) Math.floor(last[2]) - side / 2;
            originY = Math.max(floor, (int) Math.floor(last[1]) - side / 2);
            sizeX = side;
            sizeZ = side;
            sizeY = Math.max(1, Math.min(side, ceiling - originY));
        }

        Palette palette = new Palette();
        Runs runs = new Runs();
        for (int dx = 0; dx < sizeX; dx++) {
            for (int dy = 0; dy < sizeY; dy++) {
                for (int dz = 0; dz < sizeZ; dz++) {
                    int x = originX + dx;
                    int y = originY + dy;
                    int z = originZ + dz;
                    runs.add(y >= ceiling ? 0
                            : palette.index(materialAt(world, x, y, z, readable)));
                }
            }
        }
        runs.finish();

        JsonObject out = new JsonObject();
        JsonArray dimensions = new JsonArray();
        dimensions.add(sizeX);
        dimensions.add(sizeY);
        dimensions.add(sizeZ);
        out.add("size", dimensions);
        JsonObject origin = new JsonObject();
        origin.addProperty("x", originX);
        origin.addProperty("y", originY);
        origin.addProperty("z", originZ);
        out.add("origin", origin);
        out.add("palette", palette.toJson());
        out.add("runs", runs.toJson());
        return out;
    }

    private static String materialAt(World world, int x, int y, int z, ChunkFilter readable) {
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            return "AIR";
        }
        if (readable != null && !readable.readable(x >> 4, z >> 4)) {
            return "AIR";
        }
        Block block = world.getBlockAt(x, y, z);
        return block.getType().name();
    }

    interface ChunkFilter {
        boolean readable(int chunkX, int chunkZ);
    }

    private static final class Palette {

        private final java.util.Map<String, Integer> indices = new java.util.LinkedHashMap<>();

        private Palette() {
            indices.put("AIR", 0);
        }

        int index(String material) {
            Integer known = indices.get(material);
            if (known != null) {
                return known;
            }
            int next = indices.size();
            indices.put(material, next);
            return next;
        }

        JsonArray toJson() {
            JsonArray array = new JsonArray();
            indices.keySet().forEach(array::add);
            return array;
        }
    }

    private static final class Runs {

        private final JsonArray array = new JsonArray();
        private int current = -1;
        private int count;

        void add(int index) {
            if (index == current) {
                count++;
                return;
            }
            finish();
            current = index;
            count = 1;
        }

        void finish() {
            if (count > 0) {
                array.add(count);
                array.add(current);
                count = 0;
            }
        }

        JsonArray toJson() {
            return array;
        }
    }
}
