package me.everyone.oculusai.npc;

import com.comphenix.protocol.wrappers.WrappedGameProfile;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import me.everyone.oculusai.npc.NpcOptions;
import org.bukkit.Location;
import org.bukkit.World;

public final class Npc {

    enum Footwork { STRAFE, PRESS, RETREAT }

    public static final double WIDTH = 0.6D;
    public static final double HEIGHT = 1.8D;

    private final int entityId;
    private final UUID uuid;
    private final String name;
    private final WrappedGameProfile profile;
    private final UUID owner;
    private final World world;

    private final Set<UUID> viewers = new HashSet<>();

    private double x;
    private double y;
    private double z;
    private float yaw;
    private float pitch;

    private double maxHealth;
    private double health;
    private NpcOptions options;

    private long nextAttackTick;
    private long deathTick = -1L;
    private final double groundY;
    private long changeMovementTick;
    private long nextJumpTick;
    private long recoverUntil;
    private Footwork footwork = Footwork.STRAFE;
    private double strafeDirection = 1.0D;
    private double orbitRadius = 2.4D;
    private double velocityX;
    private double velocityY;
    private double velocityZ;
    private double verticalMovement;

    public Npc(int entityId, UUID uuid, String name, WrappedGameProfile profile,
               UUID owner, Location location, NpcOptions options) {
        this.entityId = entityId;
        this.uuid = uuid;
        this.name = name;
        this.profile = profile;
        this.owner = owner;
        this.world = location.getWorld();
        this.x = location.getX();
        this.y = location.getY();
        this.z = location.getZ();
        this.yaw = location.getYaw();
        this.pitch = location.getPitch();
        this.groundY = location.getY();
        applyOptions(options);
        this.health = this.maxHealth;
    }

    public void applyOptions(NpcOptions options) {
        this.options = options;
        double requested = options.health() > 0 ? options.health() : 20.0D;
        this.maxHealth = requested;
        this.health = Math.min(this.health <= 0 ? requested : this.health, requested);
    }

    public int entityId() {
        return entityId;
    }

    public UUID uuid() {
        return uuid;
    }

    public String name() {
        return name;
    }

    public WrappedGameProfile profile() {
        return profile;
    }

    public UUID owner() {
        return owner;
    }

    public World world() {
        return world;
    }

    public Set<UUID> viewers() {
        return viewers;
    }

    public double x() {
        return x;
    }

    public double y() {
        return y;
    }

    public double z() {
        return z;
    }

    public float yaw() {
        return yaw;
    }

    public float pitch() {
        return pitch;
    }

    public void position(double x, double y, double z) {
        verticalMovement = y - this.y;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public void rotation(float yaw, float pitch) {
        this.yaw = yaw;
        this.pitch = pitch;
    }

    public Location location() {
        return new Location(world, x, y, z, yaw, pitch);
    }

    public double health() {
        return health;
    }

    public double maxHealth() {
        return maxHealth;
    }

    public void health(double health) {
        this.health = health;
    }

    public NpcOptions options() {
        return options;
    }

    public void swung(long tick, long cooldown) {
        nextAttackTick = tick + cooldown;
    }

    public long nextAttackTick() {
        return nextAttackTick;
    }

    public boolean dying() {
        return deathTick >= 0L;
    }

    public long deathTick() {
        return deathTick;
    }

    public void deathTick(long tick) {
        this.deathTick = tick;
    }

    public void planMovement(long tick) {
        if (tick < changeMovementTick) {
            return;
        }
        var random = java.util.concurrent.ThreadLocalRandom.current();
        int roll = random.nextInt(10);
        footwork = roll < 5 ? Footwork.STRAFE : roll < 8 ? Footwork.PRESS : Footwork.RETREAT;
        if (random.nextInt(4) != 0) {
            strafeDirection = -strafeDirection;
        }
        orbitRadius = random.nextDouble(2.2D, 2.75D);
        changeMovementTick = tick + random.nextInt(8, 19);
    }

    public double strafeDirection() { return strafeDirection; }
    public double orbitRadius() { return orbitRadius; }
    public double groundY() { return groundY; }
    public double velocityX() { return velocityX; }
    public double velocityZ() { return velocityZ; }
    public Footwork footwork() { return footwork; }
    public boolean recovering(long tick) { return tick < recoverUntil; }

    public void steer(double x, double z) {
        velocityX += (x - velocityX) * 0.45D;
        velocityZ += (z - velocityZ) * 0.45D;
    }

    public void knockBack(double x, double z, long tick) {
        velocityX = x;
        velocityZ = z;
        recoverUntil = tick + 5;
        if (!airborne()) {
            velocityY = 0.24D;
        }
    }

    public boolean airborne() { return y > groundY + 0.0002D || velocityY > 0.0D; }
    public boolean falling() { return y > groundY + 0.05D && verticalMovement < 0.0D; }

    public void tryJump(long tick) {
        if (!airborne() && tick >= nextJumpTick) {
            velocityY = 0.42D;
            nextJumpTick = tick + java.util.concurrent.ThreadLocalRandom.current().nextInt(24, 44);
        }
    }

    public double verticalStep() {
        if (!airborne()) {
            velocityY = 0;
            return 0;
        }
        double delta = Math.max(groundY - y, velocityY);
        velocityY = (velocityY - 0.08D) * 0.98D;
        return delta;
    }
}
