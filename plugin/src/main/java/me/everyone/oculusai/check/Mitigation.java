package me.everyone.oculusai.check;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Chicken;
import org.bukkit.entity.EnderCrystal;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

public final class Mitigation implements Service, Listener {

    public static final List<String> AIM_MODES = List.of(
            "hits", "ghost_hits", "uno_reverse", "butter_fingers", "dizzy", "off");
    public static final List<String> CRYSTAL_MODES = List.of(
            "chicken_pop", "confetti", "crystal_reverse", "off");

    private static final long CRYSTAL_TROLL_WINDOW_MS = 8_000L;
    private static final long CHICKEN_LIFETIME_TICKS = 40L;
    private static final int MAX_ACTIVE_CHICKENS = 16;

    private final OculusAI plugin;
    private final Map<UUID, AtomicInteger> reducedHits = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> cancelledHits = new ConcurrentHashMap<>();
    private final Map<UUID, Long> crystalTrollUntil = new ConcurrentHashMap<>();
    private final Set<Chicken> activeChickens = ConcurrentHashMap.newKeySet();

    public Mitigation(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(this);
        for (Chicken chicken : activeChickens) {
            if (chicken != null && chicken.isValid()) {
                chicken.remove();
            }
        }
        activeChickens.clear();
        crystalTrollUntil.clear();
        reducedHits.clear();
        cancelledHits.clear();
    }

    public void forget(UUID uuid) {
        if (uuid != null) {
            reducedHits.remove(uuid);
            cancelledHits.remove(uuid);
            crystalTrollUntil.remove(uuid);
        }
    }

    public int reducedHits(UUID uuid) {
        AtomicInteger counter = uuid == null ? null : reducedHits.get(uuid);
        return counter == null ? 0 : counter.get();
    }

    public int cancelledHits(UUID uuid) {
        AtomicInteger counter = uuid == null ? null : cancelledHits.get(uuid);
        return counter == null ? 0 : counter.get();
    }

    public String aimMode() {
        String raw = plugin.getConfig().getString("mitigation.aim-mode", "hits");
        if (raw == null) return "hits";
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        return AIM_MODES.contains(norm) ? norm : "hits";
    }

    public String crystalMode() {
        String raw = plugin.getConfig().getString("mitigation.crystal-mode", "chicken_pop");
        if (raw == null) return "chicken_pop";
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        return CRYSTAL_MODES.contains(norm) ? norm : "chicken_pop";
    }

    public static String displayMode(String mode) {
        return switch (mode == null ? "" : mode.toLowerCase(Locale.ROOT)) {
            case "hits" -> "Hits";
            case "ghost_hits" -> "Ghost Hits";
            case "uno_reverse" -> "Uno Reverse";
            case "butter_fingers" -> "Butter Fingers";
            case "dizzy" -> "Dizzy";
            case "chicken_pop" -> "Chicken Pop";
            case "confetti" -> "Confetti";
            case "crystal_reverse" -> "Crystal Reverse";
            case "off" -> "Off";
            default -> mode == null ? "Hits" : mode;
        };
    }

    public void armCrystalTroll(UUID uuid) {
        if (uuid != null && !"off".equals(crystalMode()) && plugin.config().mitigationEnabled()) {
            crystalTrollUntil.put(uuid, System.currentTimeMillis() + CRYSTAL_TROLL_WINDOW_MS);
        }
    }

    public double trollChance() {
        double v = plugin.getConfig().getDouble("mitigation.troll-chance", 1.0D);
        return Math.max(0.1D, Math.min(1.0D, v));
    }

    public double reversePower() {
        double v = plugin.getConfig().getDouble("mitigation.reverse-power", 1.0D);
        return Math.max(0.4D, Math.min(2.5D, v));
    }

    public int trollDurationSeconds() {
        int v = plugin.getConfig().getInt("mitigation.troll-duration-sec", 2);
        return Math.max(1, Math.min(10, v));
    }

    public boolean trollEffects() {
        return plugin.getConfig().getBoolean("mitigation.troll-effects", true);
    }

    public double multiplierFor(PlayerData data) {
        Config cfg = plugin.config();
        if (data == null || !cfg.mitigationEnabled() || !"hits".equals(aimMode())) {
            return 1.0D;
        }
        return multiplier(data.buffer(), cfg.mitigationStartAt(),
                cfg.mitigationFullAt(), cfg.mitigationMinMultiplier());
    }

    public static double multiplier(double buffer, double startAt, double fullAt, double minMultiplier) {
        if (!Double.isFinite(buffer) || buffer <= startAt) {
            return 1.0D;
        }
        double floor = Math.max(0.0D, Math.min(1.0D, minMultiplier));
        if (fullAt <= startAt || buffer >= fullAt) {
            return floor;
        }
        double progress = (buffer - startAt) / (fullAt - startAt);
        return 1.0D - progress * (1.0D - floor);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        Config cfg = plugin.config();
        if (!cfg.mitigationEnabled() || !cfg.analysisEnabled()) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (plugin.bypass().isBypassed(attacker)) {
            return;
        }

        // Crystal mitigation / trolling
        if (event.getEntity() instanceof EnderCrystal crystal) {
            handleCrystalHit(event, attacker, crystal);
            return;
        }

        if (cfg.mitigationOnlyPlayers() && !(event.getEntity() instanceof Player)) {
            return;
        }
        String mode = aimMode();
        if ("off".equals(mode)) {
            return;
        }
        PlayerData data = plugin.data().get(attacker);
        if (data == null || data.recording() || data.bufferFalling()) {
            return;
        }

        double buffer = data.buffer();
        double prob = data.probability();
        double cancelChance = cfg.mitigationCancelChance();
        boolean overBuffer = buffer >= cfg.mitigationCancelAt();
        boolean overProb = data.bufferRising()
                && cfg.mitigationCancelProb() > 0.0D
                && Double.isFinite(prob) && prob >= cfg.mitigationCancelProb();
        boolean shouldTrigger = (cancelChance > 0.0D && (overBuffer || overProb)
                && (cancelChance >= 1.0D || ThreadLocalRandom.current().nextDouble() < cancelChance));

        if (!"hits".equals(mode)) {
            if (!shouldTrigger && buffer <= cfg.mitigationStartAt()) {
                return;
            }
            double chance = trollChance();
            if (chance < 1.0D && ThreadLocalRandom.current().nextDouble() >= chance) {
                return;
            }
            applyAimTroll(event, attacker, data, mode);
            return;
        }

        if (shouldTrigger) {
            event.setCancelled(true);
            cancelledHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
            plugin.alerts().suppression(data, "Hits", "aim");
            return;
        }

        if (buffer <= cfg.mitigationStartAt()) {
            return;
        }
        double scale = multiplier(buffer, cfg.mitigationStartAt(),
                cfg.mitigationFullAt(), cfg.mitigationMinMultiplier());
        if (scale < 0.999D) {
            event.setDamage(event.getDamage() * scale);
            reducedHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
            plugin.alerts().suppression(data, "Hits", "aim");
        }
    }

    private void applyAimTroll(EntityDamageByEntityEvent event, Player attacker, PlayerData data, String mode) {
        Location targetLoc = event.getEntity().getLocation();
        World world = attacker.getWorld();
        boolean fx = trollEffects();
        double power = reversePower();
        int durTicks = trollDurationSeconds() * 20;
        switch (mode) {
            case "ghost_hits" -> {
                event.setDamage(0.0D);
                cancelledHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
                if (fx) {
                    attacker.playSound(targetLoc, Sound.ENTITY_PLAYER_ATTACK_WEAK, 0.9F, 1.1F);
                    world.spawnParticle(Particle.CRIT, targetLoc.clone().add(0.0D, 1.1D, 0.0D), 6, 0.25D, 0.25D, 0.25D, 0.05D);
                }
            }
            case "uno_reverse" -> {
                event.setCancelled(true);
                cancelledHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
                Vector away = attacker.getLocation().toVector().subtract(targetLoc.toVector());
                away.setY(0.0D);
                if (away.lengthSquared() < 1.0e-4D) {
                    away = attacker.getLocation().getDirection().multiply(-1.0D).setY(0.0D);
                }
                away.normalize().multiply(0.85D * power).setY(Math.min(0.95D, 0.42D * power));
                attacker.setVelocity(away);
                if (fx) {
                    world.playSound(attacker.getLocation(), Sound.ENTITY_VILLAGER_NO, 1.0F, 0.9F);
                    spawnParticleSafe(world, attacker.getEyeLocation(), 4, 0.3D, 0.3D, 0.3D, 0.0D, "ANGRY_VILLAGER", "VILLAGER_ANGRY", "CLOUD");
                }
            }
            case "butter_fingers" -> {
                event.setCancelled(true);
                cancelledHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
                int cur = attacker.getInventory().getHeldItemSlot();
                int next = (cur + 1 + ThreadLocalRandom.current().nextInt(8)) % 9;
                attacker.getInventory().setHeldItemSlot(next);
                if (fx) {
                    attacker.playSound(attacker.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.7F, 0.6F);
                }
            }
            case "dizzy" -> {
                event.setDamage(event.getDamage() * 0.25D);
                reducedHits.computeIfAbsent(attacker.getUniqueId(), k -> new AtomicInteger()).incrementAndGet();
                PotionEffectType nausea = PotionEffectType.getByName("CONFUSION");
                if (nausea == null) {
                    nausea = PotionEffectType.getByName("NAUSEA");
                }
                if (nausea != null) {
                    attacker.addPotionEffect(new PotionEffect(nausea, durTicks + 10, 0, false, false, false));
                }
                PotionEffectType slow = PotionEffectType.getByName("SLOW");
                if (slow == null) {
                    slow = PotionEffectType.getByName("SLOWNESS");
                }
                if (slow != null) {
                    attacker.addPotionEffect(new PotionEffect(slow, durTicks, 0, false, false, false));
                }
            }
            default -> {
                return;
            }
        }
        plugin.alerts().suppression(data, displayMode(mode), "aim");
    }

    private void handleCrystalHit(EntityDamageByEntityEvent event, Player player, EnderCrystal crystal) {
        String mode = crystalMode();
        if ("off".equals(mode)) {
            return;
        }
        Long until = crystalTrollUntil.get(player.getUniqueId());
        if (until == null || System.currentTimeMillis() > until) {
            crystalTrollUntil.remove(player.getUniqueId());
            return;
        }
        double chance = trollChance();
        if (chance < 1.0D && ThreadLocalRandom.current().nextDouble() >= chance) {
            return;
        }
        event.setCancelled(true);
        Location loc = crystal.getLocation().clone();
        World world = loc.getWorld();
        crystal.remove();
        if (world == null) {
            return;
        }

        boolean fx = trollEffects();
        double power = reversePower();
        long lifetimeTicks = trollDurationSeconds() * 20L;

        switch (mode) {
            case "chicken_pop" -> {
                if (fx) {
                    world.playSound(loc, Sound.ENTITY_CHICKEN_HURT, 1.2F, 1.35F);
                    world.spawnParticle(Particle.CLOUD, loc.clone().add(0.0D, 0.5D, 0.0D), 12, 0.3D, 0.3D, 0.3D, 0.05D);
                    world.spawnParticle(Particle.HEART, loc.clone().add(0.0D, 0.9D, 0.0D), 4, 0.25D, 0.25D, 0.25D, 0.02D);
                }
                if (activeChickens.size() < MAX_ACTIVE_CHICKENS) {
                    Chicken chicken = world.spawn(loc, Chicken.class, entity -> {
                        entity.setInvulnerable(true);
                        entity.setSilent(!fx);
                        entity.setPersistent(false);
                        entity.setCanPickupItems(false);
                        ThreadLocalRandom rnd = ThreadLocalRandom.current();
                        entity.setVelocity(new Vector(
                                (rnd.nextDouble() - 0.5D) * 0.35D,
                                0.35D,
                                (rnd.nextDouble() - 0.5D) * 0.35D));
                    });
                    activeChickens.add(chicken);
                    plugin.mainThread().after(() -> plugin.platform().onEntity(chicken, () -> {
                        activeChickens.remove(chicken);
                        if (chicken.isValid()) {
                            Location endLoc = chicken.getLocation();
                            if (fx && endLoc.getWorld() != null) {
                                endLoc.getWorld().spawnParticle(
                                        Particle.CLOUD, endLoc.add(0.0D, 0.4D, 0.0D), 8, 0.2D, 0.2D, 0.2D, 0.03D);
                            }
                            chicken.remove();
                        }
                    }), lifetimeTicks);
                }
            }
            case "confetti" -> {
                if (fx) {
                    world.playSound(loc, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1.1F, 1.2F);
                    spawnParticleSafe(world, loc.clone().add(0.0D, 0.6D, 0.0D), 28, 0.4D, 0.4D, 0.4D, 0.14D, "FIREWORK", "FIREWORKS_SPARK", "CRIT");
                    world.spawnParticle(Particle.NOTE, loc.clone().add(0.0D, 1.0D, 0.0D), 8, 0.4D, 0.3D, 0.4D, 1.0D);
                }
            }
            case "crystal_reverse" -> {
                Vector away = player.getLocation().toVector().subtract(loc.toVector());
                away.setY(0.0D);
                if (away.lengthSquared() < 1.0e-4D) {
                    away = player.getLocation().getDirection().multiply(-1.0D).setY(0.0D);
                }
                away.normalize().multiply(1.05D * power).setY(Math.min(1.1D, 0.55D * power));
                player.setVelocity(away);
                if (fx) {
                    world.playSound(loc, Sound.ENTITY_VILLAGER_NO, 1.1F, 0.85F);
                    world.spawnParticle(Particle.CLOUD, loc.clone().add(0.0D, 0.5D, 0.0D), 14, 0.3D, 0.3D, 0.3D, 0.06D);
                }
            }
            default -> {
                return;
            }
        }

        PlayerData data = plugin.data().get(player);
        if (data != null) {
            plugin.alerts().suppression(data, displayMode(mode), "crystal");
        }
    }

    private static void spawnParticleSafe(World world, Location loc, int count,
                                          double ox, double oy, double oz, double extra, String... names) {
        for (String name : names) {
            try {
                world.spawnParticle(Particle.valueOf(name), loc, count, ox, oy, oz, extra);
                return;
            } catch (IllegalArgumentException ignored) {
            }
        }
    }
}
