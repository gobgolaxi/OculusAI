package me.everyone.oculusai.check.punishment;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

public final class Animations {

    public static final String NONE = "none";
    public static final String ASCEND = "ascend";
    public static final String VORTEX = "vortex";
    public static final String LIGHTNING = "lightning";
    public static final String TCK_BUS = "tck_bus";
    public static final String FPV_DRONE = "fpv_drone";
    public static final String WARDEN = "warden";
    public static final String RANDOM = "random";
    public static final String RANDOM_CLASSIC = "random_classic";
    public static final String RANDOM_RU = "random_ru";

    public static final String DEFAULT = ASCEND;

    public static final List<String> ALL =
            List.of(NONE, ASCEND, VORTEX, LIGHTNING, WARDEN, TCK_BUS, FPV_DRONE, RANDOM, RANDOM_CLASSIC, RANDOM_RU);

    private static final List<String> PICKABLE_ALL =
            List.of(ASCEND, VORTEX, LIGHTNING, WARDEN, TCK_BUS, FPV_DRONE);

    private static final List<String> PICKABLE_CLASSIC =
            List.of(ASCEND, VORTEX, LIGHTNING, WARDEN);

    private static final List<String> PICKABLE_RU =
            List.of(TCK_BUS, FPV_DRONE);

    private static final int DURATION_SHORT = 40;
    private static final int DURATION_LONG = 48;

    private static final double LAUNCH = 0.85D;
    private static final double LIFT = 0.11D;

    private static final Particle DUST = particle("DUST", "REDSTONE");
    private static final Particle END_ROD = particle("END_ROD", "CRIT");
    private static final Particle ELECTRIC_SPARK = particle("ELECTRIC_SPARK", "CRIT_MAGIC", "CRIT");
    private static final Particle SOUL = particle("SOUL_FIRE_FLAME", "SOUL", "SMOKE");
    private static final Particle PORTAL = particle("REVERSE_PORTAL", "PORTAL", "SMOKE");
    private static final Particle SONIC = particle("SONIC_BOOM", "EXPLOSION_LARGE", "EXPLOSION");
    private static final Particle CLOUD = particle("CLOUD", "SMOKE");

    private static final Color ICE_WHITE = Color.fromRGB(0xF0F9FF);
    private static final Color SKY_CYAN = Color.fromRGB(0x38BDF8);
    private static final Color DEEP_BLUE = Color.fromRGB(0x2563EB);
    private static final Color VIOLET = Color.fromRGB(0xA855F7);
    private static final Color VOID_PURPLE = Color.fromRGB(0x4C1D95);
    private static final Color ELECTRIC_CYAN = Color.fromRGB(0x7DD3FC);

    private static volatile String lastDrawn = "";

    private Animations() {
    }

    public static String normalise(String id) {
        String lower = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("explode") || lower.equals("wither")) {
            return VORTEX;
        }
        if (lower.equals("firework")) {
            return ASCEND;
        }
        if (lower.equals("bus") || lower.equals("tck") || lower.equals("tckbus") || lower.equals("busik")) {
            return TCK_BUS;
        }
        if (lower.equals("fpv") || lower.equals("drone") || lower.equals("fpvdrone")) {
            return FPV_DRONE;
        }
        if (lower.equals("sculk") || lower.equals("варден")) {
            return WARDEN;
        }
        if (lower.equals("russia") || lower.equals("ru") || lower.equals("россия")) {
            return RANDOM_RU;
        }
        if (lower.equals("classic") || lower.equals("random-classic")) {
            return RANDOM_CLASSIC;
        }
        return ALL.contains(lower) ? lower : DEFAULT;
    }

    public static String next(String id) {
        int index = ALL.indexOf(normalise(id));
        return ALL.get((index + 1) % ALL.size());
    }

    public static boolean isRandomPool(String id) {
        String mode = normalise(id);
        return mode.equals(RANDOM) || mode.equals(RANDOM_CLASSIC) || mode.equals(RANDOM_RU);
    }

    public static String pick(String id) {
        String chosen = normalise(id);
        List<String> source = switch (chosen) {
            case RANDOM -> PICKABLE_ALL;
            case RANDOM_CLASSIC -> PICKABLE_CLASSIC;
            case RANDOM_RU -> PICKABLE_RU;
            default -> null;
        };
        if (source == null) {
            return chosen;
        }
        List<String> pool = source;
        if (source.size() > 1 && source.contains(lastDrawn)) {
            pool = new ArrayList<>(source);
            pool.remove(lastDrawn);
        }
        String drawn = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
        lastDrawn = drawn;
        return drawn;
    }

    public static int ticks(String chosen) {
        return switch (normalise(chosen)) {
            case NONE -> 0;
            case LIGHTNING -> DURATION_SHORT;
            case TCK_BUS -> TckBusAnimation.DURATION;
            case FPV_DRONE -> FpvDroneAnimation.DURATION;
            case WARDEN -> WardenAnimation.DURATION;
            default -> DURATION_LONG;
        };
    }

    public static boolean usesCustomCamera(String chosen) {
        String mode = normalise(chosen);
        return mode.equals(TCK_BUS) || mode.equals(FPV_DRONE) || mode.equals(WARDEN);
    }

    public static void start(Player player, String chosen) {
        String mode = normalise(chosen);
        if (mode.equals(NONE)) {
            return;
        }
        if (mode.equals(TCK_BUS)) {
            TckBusAnimation.start(player);
            return;
        }
        if (mode.equals(FPV_DRONE)) {
            FpvDroneAnimation.start(player);
            return;
        }
        if (mode.equals(WARDEN)) {
            WardenAnimation.start(player);
            return;
        }
        player.setVelocity(new Vector(0.0D, mode.equals(VORTEX) ? 0.55D : LAUNCH, 0.0D));
        Location where = player.getLocation();
        World world = where.getWorld();
        if (world == null) {
            return;
        }
        ring(world, where.clone().add(0.0D, 0.15D, 0.0D), 1.15D, 0.0D, 20, accent(mode), 1.1F);
        switch (mode) {
            case ASCEND -> {
                play(world, where, 0.9F, 1.35F, "BLOCK_BEACON_ACTIVATE", "ENTITY_ENDER_DRAGON_FLAP");
                spawn(world, where.clone().add(0.0D, 0.8D, 0.0D), 12, 0.35D, END_ROD);
            }
            case VORTEX -> {
                play(world, where, 0.9F, 0.65F, "BLOCK_END_PORTAL_SPAWN", "ENTITY_WITHER_SPAWN");
                spawn(world, where.clone().add(0.0D, 1.0D, 0.0D), 18, 0.55D, PORTAL);
            }
            case LIGHTNING -> {
                world.strikeLightningEffect(where);
                play(world, where, 0.85F, 1.1F, "ITEM_TRIDENT_THUNDER", "ENTITY_LIGHTNING_BOLT_THUNDER");
            }
            default -> {
            }
        }
    }

    public static void frame(Player player, String chosen, int tick, int total) {
        String mode = normalise(chosen);
        if (mode.equals(NONE) || !player.isOnline()) {
            return;
        }
        if (mode.equals(TCK_BUS)) {
            TckBusAnimation.frame(player, tick);
            return;
        }
        if (mode.equals(FPV_DRONE)) {
            FpvDroneAnimation.frame(player, tick);
            return;
        }
        if (mode.equals(WARDEN)) {
            WardenAnimation.frame(player, tick);
            return;
        }
        double progress = Math.min(1.0D, (double) tick / Math.max(1, total));
        double lift = mode.equals(VORTEX) ? 0.06D : LIFT;
        player.setVelocity(new Vector(0.0D, lift, 0.0D));

        Location where = player.getLocation();
        World world = where.getWorld();
        if (world == null) {
            return;
        }
        Location centre = where.clone().add(0.0D, 1.0D, 0.0D);

        switch (mode) {
            case ASCEND -> frameAscend(world, centre, where, tick, total, progress);
            case VORTEX -> frameVortex(world, centre, where, tick, total, progress);
            case LIGHTNING -> frameLightning(world, centre, where, tick, total, progress);
            default -> {
            }
        }
    }

    private static void frameAscend(World world, Location centre, Location where,
                                    int tick, int total, double progress) {
        // Double luminous cyan + white DNA helix rising around the player
        double turn = tick * 0.36D;
        double radius = 1.05D - progress * 0.25D;
        for (int s = 0; s < 3; s++) {
            double a = turn - s * 0.22D;
            double h = -0.75D + (progress * 1.55D) + 0.25D * Math.sin(a);
            dot(world, centre, radius, a, h, SKY_CYAN, 1.2F);
            dot(world, centre, radius, a + Math.PI, -h * 0.65D, ICE_WHITE, 0.95F);
        }
        if (tick % 6 == 0) {
            ring(world, where.clone().add(0.0D, 0.2D + progress * 1.6D, 0.0D),
                    0.75D + progress * 0.9D, turn, 16, SKY_CYAN, 0.95F);
            play(world, where, 0.65F, 0.9F + (float) (1.1D * progress),
                    "BLOCK_AMETHYST_BLOCK_CHIME", "BLOCK_NOTE_BLOCK_CHIME");
        }
        spawn(world, centre, 3, 0.32D, END_ROD);
    }

    private static void frameVortex(World world, Location centre, Location where,
                                    int tick, int total, double progress) {
        // Collapsing dark-violet singularity swirling inward
        double turn = tick * 0.45D;
        double radius = Math.max(0.25D, 1.95D * (1.0D - progress * 0.82D));
        for (int arm = 0; arm < 3; arm++) {
            double baseAngle = turn + arm * (2.0D * Math.PI / 3.0D);
            double yOff = (arm - 1) * 0.35D * (1.0D - progress);
            dot(world, centre, radius, baseAngle, yOff, VIOLET, 1.35F);
            dot(world, centre, radius * 0.72D, baseAngle - 0.35D, -yOff, VOID_PURPLE, 1.15F);
        }
        if (tick % 4 == 0) {
            ring(world, centre, radius, -turn, 14, ICE_WHITE, 0.75F);
            spawn(world, centre, 4, radius * 0.45D, PORTAL);
            spawn(world, centre, 2, 0.25D, SOUL);
        }
        if (tick % 8 == 0) {
            play(world, where, 0.65F, 0.55F + (float) (0.95D * progress),
                    "BLOCK_PORTAL_AMBIENT", "ENTITY_ENDERMAN_TELEPORT");
        }
    }

    private static void frameLightning(World world, Location centre, Location where,
                                       int tick, int total, double progress) {
        // Electric plasma rings + vertical crackling arcs
        double turn = tick * 0.42D;
        double radius = 1.1D + 0.25D * Math.sin(tick * 0.5D);
        for (int i = 0; i < 4; i++) {
            double a = turn + i * (Math.PI * 0.5D);
            double h = -0.8D + (i % 2 == 0 ? 1.0D : -1.0D) * 0.55D * Math.cos(turn);
            dot(world, centre, radius, a, h, ELECTRIC_CYAN, 1.1F);
            dot(world, centre, radius * 0.85D, a + 0.25D, -h, DEEP_BLUE, 1.0F);
        }
        spawn(world, centre, 7, 0.55D, ELECTRIC_SPARK);
        if (tick % 6 == 0) {
            ring(world, centre.clone().add(0.0D, 0.6D, 0.0D), 1.45D - progress * 0.5D, turn, 16, ICE_WHITE, 0.9F);
            play(world, where, 0.55F, 1.2F + (float) (0.8D * progress),
                    "BLOCK_RESPAWN_ANCHOR_CHARGE", "ENTITY_CREEPER_PRIMED");
        }
    }

    public static void finish(World world, Location where, String chosen) {
        finish(world, where, chosen, null);
    }

    public static void finish(World world, Location where, String chosen, java.util.UUID uuid) {
        String mode = normalise(chosen);
        if (mode.equals(TCK_BUS)) {
            TckBusAnimation.finish(world, where, uuid);
            return;
        }
        if (mode.equals(FPV_DRONE)) {
            FpvDroneAnimation.finish(world, where, uuid);
            return;
        }
        if (mode.equals(WARDEN)) {
            WardenAnimation.finish(world, where, uuid);
            return;
        }
        if (world == null || mode.equals(NONE)) {
            return;
        }
        Location centre = where.clone().add(0.0D, 1.0D, 0.0D);
        ring(world, centre, 2.35D, 0.0D, 32, accent(mode), 1.25F);
        ring(world, centre.clone().add(0.0D, 0.45D, 0.0D), 1.45D, Math.PI / 16.0D, 22, highlight(mode), 1.0F);
        switch (mode) {
            case ASCEND -> {
                spawn(world, centre, 1, 0.0D, SONIC);
                spawn(world, centre, 32, 0.55D, END_ROD);
                spawn(world, centre, 26, 0.65D, CLOUD);
                play(world, where, 1.0F, 1.5F, "ENTITY_WARDEN_SONIC_BOOM", "ENTITY_PLAYER_LEVELUP");
            }
            case VORTEX -> {
                spawn(world, centre, 1, 0.0D, SONIC);
                spawn(world, centre, 45, 0.65D, PORTAL);
                spawn(world, centre, 24, 0.5D, SOUL);
                play(world, where, 1.0F, 0.75F, "ENTITY_WITHER_DEATH", "ENTITY_GENERIC_EXPLODE");
            }
            case LIGHTNING -> {
                world.strikeLightningEffect(where);
                spawn(world, centre, 36, 0.7D, ELECTRIC_SPARK);
                play(world, where, 1.0F, 0.9F, "ITEM_TRIDENT_THUNDER", "ENTITY_LIGHTNING_BOLT_IMPACT");
            }
            default -> {
            }
        }
    }

    public static void cleanup(java.util.UUID uuid) {
        if (uuid != null) {
            TckBusAnimation.cleanup(uuid);
            FpvDroneAnimation.cleanup(uuid);
            WardenAnimation.cleanup(uuid);
        }
    }

    public static int spillEvery(String chosen) {
        return switch (normalise(chosen)) {
            case ASCEND -> 6;
            case VORTEX -> 5;
            case LIGHTNING -> 7;
            case TCK_BUS -> 2;
            case FPV_DRONE -> 2;
            case WARDEN -> 2;
            default -> 0;
        };
    }

    public static boolean canSpill(String chosen, int tick) {
        String mode = normalise(chosen);
        if (mode.equals(TCK_BUS)) {
            return tick >= TckBusAnimation.SPILL_START && tick <= TckBusAnimation.SPILL_END;
        }
        if (mode.equals(FPV_DRONE)) {
            return tick >= FpvDroneAnimation.SPILL_START && tick <= FpvDroneAnimation.SPILL_END;
        }
        if (mode.equals(WARDEN)) {
            return tick >= WardenAnimation.SPILL_START && tick <= WardenAnimation.SPILL_END;
        }
        return true;
    }

    public static int spillBeats(String chosen, int total, int beat) {
        if (beat <= 0) {
            return 1;
        }
        String mode = normalise(chosen);
        if (mode.equals(TCK_BUS)) {
            return Math.max(1, (TckBusAnimation.SPILL_END - TckBusAnimation.SPILL_START) / beat);
        }
        if (mode.equals(FPV_DRONE)) {
            return Math.max(1, (FpvDroneAnimation.SPILL_END - FpvDroneAnimation.SPILL_START) / beat);
        }
        if (mode.equals(WARDEN)) {
            return Math.max(1, (WardenAnimation.SPILL_END - WardenAnimation.SPILL_START) / beat);
        }
        return Math.max(1, total / beat);
    }

    public static Location spillOrigin(Player player, String chosen) {
        if (normalise(chosen).equals(TCK_BUS)) {
            return TckBusAnimation.spillOrigin(player);
        }
        return player.getLocation().clone().add(0.0D, 1.0D, 0.0D);
    }

    public static Vector spill(Player player, String chosen) {
        String mode = normalise(chosen);
        if (mode.equals(TCK_BUS)) {
            return TckBusAnimation.spillVelocity(player);
        }
        if (mode.equals(FPV_DRONE)) {
            return FpvDroneAnimation.spillVelocity();
        }
        if (mode.equals(WARDEN)) {
            return WardenAnimation.spillVelocity();
        }
        return spill();
    }

    public static void spilled(World world, Location where) {
        if (world == null) {
            return;
        }
        play(world, where, 0.9F, 0.85F, "BLOCK_CHEST_OPEN");
        play(world, where, 0.8F, 1.35F, "ENTITY_ITEM_FRAME_BREAK");
    }

    public static Vector spill() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return new Vector(
                random.nextDouble(-0.35D, 0.35D),
                random.nextDouble(0.35D, 0.75D),
                random.nextDouble(-0.35D, 0.35D));
    }

    private static Color accent(String mode) {
        return switch (mode) {
            case VORTEX -> VIOLET;
            case LIGHTNING -> ELECTRIC_CYAN;
            default -> SKY_CYAN;
        };
    }

    private static Color highlight(String mode) {
        return switch (mode) {
            case VORTEX -> VOID_PURPLE;
            case LIGHTNING -> DEEP_BLUE;
            default -> ICE_WHITE;
        };
    }

    private static void ring(World world, Location centre, double radius, double turn,
                             int points, Color color, float size) {
        double step = 2.0D * Math.PI / points;
        for (int index = 0; index < points; index++) {
            dot(world, centre, radius, turn + index * step, 0.0D, color, size);
        }
    }

    private static void dot(World world, Location centre, double radius, double angle,
                            double height, Color color, float size) {
        if (DUST != null) {
            world.spawnParticle(DUST, centre.getX() + Math.cos(angle) * radius,
                    centre.getY() + height, centre.getZ() + Math.sin(angle) * radius,
                    1, 0.0D, 0.0D, 0.0D, 0.0D, new Particle.DustOptions(color, size));
        }
    }

    private static void spawn(World world, Location where, int count, double spread,
                              Particle particle) {
        if (particle != null && count > 0) {
            world.spawnParticle(particle, where, count, spread, spread, spread, 0.0D);
        }
    }

    private static void play(World world, Location where, float volume, float pitch,
                             String... names) {
        Sound sound = sound(names);
        if (sound != null) {
            world.playSound(where, sound, volume, pitch);
        }
    }

    private static Particle particle(String... names) {
        for (String name : names) {
            try {
                return Particle.valueOf(name);
            } catch (IllegalArgumentException absent) {
            }
        }
        return null;
    }

    private static Sound sound(String... names) {
        return me.everyone.oculusai.core.text.Sounds.firstOf(null, names);
    }
}
