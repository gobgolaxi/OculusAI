package me.everyone.oculusai.npc;

import me.everyone.packetapi.wrapper.PlayerInfoPackets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;
import me.everyone.oculusai.player.combat.MeleeReach;

public final class Npc {

    enum Footwork { STRAFE, PRESS, RETREAT }

    public static final double WIDTH = 0.6D;
    public static final double HEIGHT = 1.8D;

    private final int entityId;
    private final UUID uuid;
    private final String name;
    private final PlayerInfoPackets.ProfileEntry profile;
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
    private long lastHurtTick = -100L;
    private long deathTick = -1L;
    private double groundY;
    private long changeMovementTick;
    private long nextJumpTick;
    private long recoverUntil;
    private Footwork footwork = Footwork.STRAFE;
    private double strafeDirection = 1.0D;
    private double orbitRadius = 1.5D;
    private double velocityX;
    private double velocityY;
    private double velocityZ;
    private double verticalMovement;
    private boolean onGround = true;

    public Npc(int entityId, UUID uuid, String name, PlayerInfoPackets.ProfileEntry profile,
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
        this.orbitRadius = options.distance();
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

    public PlayerInfoPackets.ProfileEntry profile() {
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

    public boolean withinMeleeReach(Location eye) {
        return MeleeReach.withinReach(eye, boundingBox());
    }

    public BoundingBox boundingBox() {
        double halfWidth = WIDTH * 0.5D;
        return new BoundingBox(
                x - halfWidth, y, z - halfWidth,
                x + halfWidth, y + HEIGHT, z + halfWidth);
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

    public boolean canBeHurt(long tick, long cooldown) {
        return tick - lastHurtTick >= cooldown;
    }

    public void markHurt(long tick) {
        lastHurtTick = tick;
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
        ThreadLocalRandom random = ThreadLocalRandom.current();
        int roll = random.nextInt(10);
        footwork = roll < 5 ? Footwork.STRAFE : roll < 8 ? Footwork.PRESS : Footwork.RETREAT;
        if (random.nextBoolean()) {
            strafeDirection = -strafeDirection;
        }
        double baseDist = options != null ? options.distance() : NpcOptions.DEFAULT_DISTANCE;
        double spread = Math.max(0.12D, baseDist * 0.12D);
        orbitRadius = random.nextDouble(
                Math.max(0.6D, baseDist - spread),
                Math.min(6.5D, baseDist + spread));
        changeMovementTick = tick + random.nextInt(16, 36);
    }

    public void flipStrafe(long tick) {
        strafeDirection = -strafeDirection;
        changeMovementTick = Math.max(changeMovementTick, tick + 12);
    }

    public double strafeDirection() { return strafeDirection; }
    public double orbitRadius() { return orbitRadius; }
    public double groundY() { return groundY; }
    public void groundY(double groundY) { this.groundY = groundY; }
    public double velocityX() { return velocityX; }
    public double velocityY() { return velocityY; }
    public double velocityZ() { return velocityZ; }
    public Footwork footwork() { return footwork; }
    public boolean recovering(long tick) { return tick < recoverUntil; }

    public void steer(double targetX, double targetZ) {
        double accel = onGround ? 0.34D : 0.16D;
        velocityX += (targetX - velocityX) * accel;
        velocityZ += (targetZ - velocityZ) * accel;
    }

    public void applyDrag() {
        double drag = onGround ? 0.80D : 0.91D;
        velocityX *= drag;
        velocityZ *= drag;
        if (Math.abs(velocityX) < 0.003D) {
            velocityX = 0.0D;
        }
        if (Math.abs(velocityZ) < 0.003D) {
            velocityZ = 0.0D;
        }
    }

    public void knockBack(double x, double z, long tick) {
        velocityX = velocityX * 0.5D + x;
        velocityZ = velocityZ * 0.5D + z;
        recoverUntil = tick + 6;
        if (onGround) {
            velocityY = 0.36D;
            onGround = false;
        }
    }

    public boolean onGround() {
        return onGround;
    }

    public boolean airborne() {
        return !onGround || velocityY > 0.0D;
    }

    public boolean falling() {
        return !onGround && verticalMovement < -0.02D;
    }

    public void onGround(boolean grounded) {
        this.onGround = grounded;
        if (grounded && velocityY < 0.0D) {
            velocityY = 0.0D;
        }
    }

    public void velocityY(double vy) {
        this.velocityY = vy;
    }

    public void tryJump(long tick) {
        if (onGround && tick >= nextJumpTick) {
            velocityY = 0.42D;
            onGround = false;
            nextJumpTick = tick + ThreadLocalRandom.current().nextInt(28, 52);
        }
    }

    public double nextVerticalStep(double floorY) {
        this.groundY = floorY;
        if (onGround && y <= floorY + 0.01D && velocityY <= 0.0D) {
            velocityY = 0.0D;
            return floorY - y;
        }
        double nextY = y + velocityY;
        if (nextY <= floorY && velocityY <= 0.0D) {
            double delta = floorY - y;
            velocityY = 0.0D;
            onGround = true;
            return delta;
        }
        onGround = false;
        double delta = velocityY;
        velocityY = (velocityY - 0.08D) * 0.98D;
        if (velocityY < -1.2D) {
            velocityY = -1.2D;
        }
        return delta;
    }
}
