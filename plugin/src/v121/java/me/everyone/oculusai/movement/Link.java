package me.everyone.oculusai.movement;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketType;
import me.everyone.packetapi.wrapper.PingPackets;

/** Turns one connection's packets into client ticks. All parsing happens on the connection's own thread. */
final class Link extends ChannelDuplexHandler {

    static final String NAME = "oculusai_movement";

    /** A block the server sent, or one the player may have changed ahead of the server. */
    record Change(int x, int y, int z, Object state, boolean digStart, long atNanos) {
    }

    private record Ping(long serial, long sentNanos) {
    }

    private static final int PING_BASE = 0x4F430000;
    private static final int MOST_WAITING = 400;
    private static final int MOST_HELD = 256;
    /** What a client may send for long, and how much of it may pile up behind a stalled connection. */
    private static final double PACKETS_PER_SECOND = 400.0D;
    private static final double MOST_PILED_UP = 8_000.0D;

    private final NmsClassResolver resolver;
    private final int entityId;
    private final Queue<Step> steps = new ConcurrentLinkedQueue<>();
    private final Queue<Change> changes = new ConcurrentLinkedQueue<>();
    private final AtomicInteger waiting = new AtomicInteger();

    private volatile ChannelHandlerContext context;
    private volatile long serial;
    private volatile long acked;
    private volatile long roundTripNanos = 100_000_000L;
    private volatile boolean overflowed;
    private volatile boolean ticking;
    private volatile long respawnedNanos;

    // Connection thread only.
    private final Deque<Ping> pings = new ArrayDeque<>();
    private final Deque<double[]> teleports = new ArrayDeque<>();
    private List<Step.Push> pushes = new ArrayList<>(2);
    private Step current = new Step();
    private long provenNanos = System.nanoTime();
    private boolean answeringTeleport;
    private float yaw;
    private float pitch;
    private boolean onGround;
    private volatile int keys;
    private boolean sprint;
    private final Habits habits = new Habits();
    private final Crowd crowd = new Crowd();
    /** Packets of the running client tick, kept until it is complete and can be judged as a whole. */
    private final Deque<Object> held = new ArrayDeque<>();
    private boolean holding;
    private final List<Act> acting = new ArrayList<>(2);
    private final Queue<Act> acts = new ConcurrentLinkedQueue<>();
    private double lastX = Double.NaN;
    private double lastY;
    private double lastZ;
    private long number;
    /** Ticks of the client's last second in which it used an item or clicked a block. */
    private final java.util.ArrayDeque<Long> uses = new java.util.ArrayDeque<>();
    private final java.util.ArrayDeque<Long> places = new java.util.ArrayDeque<>();
    private volatile int used;
    /** Steers a boat, and how often it began to use something while rowing it. */
    private volatile boolean steers;
    private final java.util.concurrent.atomic.AtomicInteger rowed = new java.util.concurrent.atomic.AtomicInteger();
    private volatile int placed;
    /** The tick of the last swing, hit or change of the held item. */
    private long swung;
    private double allowance = MOST_PILED_UP;
    /** Moves of the ridden vehicle: a position, a velocity with a fourth number, or a new start with a fifth. */
    private final Queue<double[]> rides = new ConcurrentLinkedQueue<>();
    private long rideFrom;
    /** Entity id of the ridden vehicle, or -1. */
    private volatile int ridden = -1;
    private boolean overlapped;
    /** A team whose members do not push each other was sent, seen by the game or only by packets. */
    private volatile boolean pushless;
    private long emittedNanos;
    private volatile double unevenNanos;
    private long countedNanos = System.nanoTime();

    Link(NmsClassResolver resolver, int entityId, float yaw, float pitch, int keys, boolean sprint) {
        this.resolver = resolver;
        this.entityId = entityId;
        this.yaw = yaw;
        this.pitch = pitch;
        this.keys = keys;
        this.sprint = sprint;
    }

    // ── For the server thread ────────────────────────────────────────────────

    /** The next tick if it is one before {@code number}. */
    Step next(long number) {
        Step first = steps.peek();
        if (first == null || first.number >= number) {
            return null;
        }
        Step step = steps.poll();
        if (step != null) {
            waiting.decrementAndGet();
        }
        return step;
    }

    Queue<double[]> rides() {
        return rides;
    }

    void ridden(int entity) {
        ridden = entity;
    }

    /** Rowing keeps the hands busy: the game starts no use then, but goes on with one begun before. */
    private void row() {
        if (steers && (keys & (Step.FORWARD | Step.BACKWARD | Step.LEFT | Step.RIGHT)) != 0) {
            rowed.incrementAndGet();
        }
    }

    void steers(boolean boat) {
        steers = boat;
    }

    /** Uses begun while rowing since the last call. */
    int rowed() {
        return rowed.getAndSet(0);
    }

    private int clicked(java.util.ArrayDeque<Long> ticks) {
        if (ticks.isEmpty() || ticks.peekLast() != number) {
            ticks.addLast(number);
        }
        while (number - ticks.peekFirst() >= 20L) {
            ticks.pollFirst();
        }
        return ticks.size();
    }

    /** In how many ticks of its last second the client used an item, or clicked a block. */
    int used(boolean block) {
        return block ? placed : used;
    }

    boolean pushless() {
        return pushless;
    }

    /** The client's ticks arrive one by one, so its own packets are not delayed. */
    boolean steady() {
        return unevenNanos < 120_000_000.0D;
    }

    Queue<Change> changes() {
        return changes;
    }

    /** The serial the next ping will carry. */
    long upcoming() {
        return serial + 1L;
    }

    int lagTicks() {
        return (int) Math.min(100L, roundTripNanos / 50_000_000L + 1L);
    }

    long roundTripNanos() {
        return roundTripNanos;
    }

    /** Whether walking keys are pressed right now. */
    boolean walking() {
        return (keys & (Step.FORWARD | Step.BACKWARD | Step.LEFT | Step.RIGHT | Step.JUMP)) != 0;
    }

    /** How long the client has answered pings without ending a tick. */
    long silentNanos() {
        return habits.silentNanos();
    }

    long respawnedNanos() {
        return respawnedNanos;
    }

    /** Ticks were dropped since the last call. */
    boolean overflowed() {
        boolean was = overflowed;
        overflowed = false;
        return was;
    }

    /** The client reports the end of each tick, without which its motion cannot be replayed. */
    boolean ticking() {
        return ticking;
    }

    io.netty.channel.Channel channel() {
        ChannelHandlerContext ctx = context;
        return ctx == null ? null : ctx.channel();
    }

    /** Takes the act the server is carrying out now; earlier ones it refused are dropped. */
    Act act(java.util.function.Predicate<Act> wanted) {
        for (Act act : acts) {
            if (wanted.test(act)) {
                while (acts.poll() != act) {
                    // Refused before anyone was asked.
                }
                return act;
            }
        }
        return null;
    }

    void ping() {
        ChannelHandlerContext ctx = context;
        if (ctx != null) {
            ctx.executor().execute(() -> ping(ctx, true));
        }
    }

    // ── Connection thread ────────────────────────────────────────────────────

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        context = ctx;
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        release(ctx);
        context = null;
    }

    private void release(ChannelHandlerContext ctx) {
        holding = false;
        Object message;
        while ((message = held.pollFirst()) != null) {
            ctx.fireChannelRead(message);
        }
    }

    private void ping(ChannelHandlerContext ctx, boolean flush) {
        if (context == null || !ctx.channel().isActive() || pings.size() > 2000) {
            return;
        }
        long number = serial + 1L;
        serial = number;
        pings.addLast(new Ping(number, System.nanoTime()));
        Object packet = PingPackets.create(resolver, PING_BASE | (int) (number & 0xFFFFL)).handle();
        if (flush) {
            ctx.writeAndFlush(packet);
        } else {
            ctx.write(packet);
        }
    }

    private boolean answered(int id) {
        if ((id & 0xFFFF0000) != PING_BASE) {
            return false;
        }
        int low = id & 0xFFFF;
        boolean known = false;
        for (Ping ping : pings) {
            if ((ping.serial() & 0xFFFFL) == low) {
                known = true;
                break;
            }
        }
        while (known) {
            Ping ping = pings.pollFirst();
            if (ping == null) {
                break;
            }
            if ((ping.serial() & 0xFFFFL) == low) {
                acked = ping.serial();
                provenNanos = ping.sentNanos();
                roundTripNanos = System.nanoTime() - ping.sentNanos();
                habits.answer(System.nanoTime());
                break;
            }
        }
        return true;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object message) throws Exception {
        boolean ours = false;
        try {
            ours = read(message);
        } catch (RuntimeException unreadable) {
            overflowed = true;
        }
        if (!ours) {
            if (holding || !held.isEmpty()) {
                held.addLast(message);
            } else {
                super.channelRead(ctx, message);
            }
        }
        if (!holding && !held.isEmpty() || held.size() > MOST_HELD) {
            release(ctx);
        }
    }

    private boolean read(Object message) {
        PacketType type = resolver.identify(message);
        count();
        switch (type) {
            case PLAY_CLIENT_POSITION, PLAY_CLIENT_POSITION_LOOK, PLAY_CLIENT_LOOK, PLAY_CLIENT_GROUND ->
                    moved(type, new PacketContainer(type, message));
            case PLAY_CLIENT_PONG -> {
                return answered(new PacketContainer(type, message).readInt(0, 0));
            }
            case PLAY_CLIENT_TELEPORT_ACCEPT -> answeringTeleport = true;
            case PLAY_CLIENT_STEER_VEHICLE -> keys = keys(new PacketContainer(type, message).fields().readSafely(0));
            case PLAY_CLIENT_ENTITY_ACTION -> {
                String action = constant(new PacketContainer(type, message), "");
                switch (action) {
                    case "START_SPRINTING" -> {
                        sprint = true;
                        habits.sprint(true, System.nanoTime());
                    }
                    case "STOP_SPRINTING" -> {
                        sprint = false;
                        habits.sprint(false, System.nanoTime());
                    }
                    case "START_FALL_FLYING" -> current.startedGliding = true;
                    default -> {
                    }
                }
            }
            case PLAY_CLIENT_ARM_ANIMATION -> swung = number;
            case PLAY_CLIENT_ATTACK -> {
                current.attacks++;
                habits.act();
                attacked(new PacketContainer(type, message).readInt(0, -1));
            }
            case PLAY_CLIENT_USE_ENTITY -> {
                // Any interaction may have been the attack; it only widens what is allowed.
                current.attacks++;
                current.itemTouched = true;
                habits.act();
                attacked(new PacketContainer(type, message).readInt(0, -1));
            }
            case PLAY_CLIENT_USE_ITEM -> {
                used = clicked(uses);
                row();
                current.itemTouched = true;
                habits.act();
            }
            case PLAY_CLIENT_HELD_ITEM_SLOT -> {
                swung = number;
                current.itemTouched = true;
                habits.slot(new PacketContainer(type, message).readInt(0, 0));
            }
            case PLAY_CLIENT_WINDOW_CLICK -> {
                current.itemTouched = true;
                habits.click(keys);
            }
            case PLAY_CLIENT_BLOCK_PLACE -> {
                placed = clicked(places);
                row();
                current.itemTouched = true;
                habits.act();
                PacketContainer packet = new PacketContainer(type, message);
                Object hit = packet.fields().readSafely(0);
                for (int i = 1; hit != null && !hit.getClass().getSimpleName().equals("BlockHitResult"); i++) {
                    hit = i < packet.fields().size() ? packet.fields().readSafely(i) : null;
                }
                if (hit != null) {
                    Object at = find(new PacketContainer(PacketType.UNKNOWN, hit), "BlockPos");
                    touched(at, false);
                    aimed(Act.Kind.PLACE, at);
                }
            }
            case PLAY_CLIENT_BLOCK_DIG -> {
                current.itemTouched = true;
                PacketContainer packet = new PacketContainer(type, message);
                String action = constant(packet, "DESTROY_BLOCK");
                if (action.startsWith("START") || action.startsWith("STOP")) {
                    Object at = find(packet, "BlockPos");
                    touched(at, action.startsWith("START"));
                    aimed(Act.Kind.DIG, at);
                    if (!acting.isEmpty()) {
                        acting.get(acting.size() - 1).start = action.startsWith("START");
                    }
                }
            }
            default -> {
                if (message.getClass().getSimpleName().equals("ServerboundClientTickEndPacket")) {
                    ticking = true;
                    habits.end(current, keys);
                    finish();
                } else if (message.getClass().getSimpleName().equals("ServerboundMoveVehiclePacket")) {
                    ride(new PacketContainer(type, message));
                }
            }
        }
        return false;
    }

    private void moved(PacketType type, PacketContainer packet) {
        boolean position = type == PacketType.PLAY_CLIENT_POSITION || type == PacketType.PLAY_CLIENT_POSITION_LOOK;
        boolean look = type == PacketType.PLAY_CLIENT_LOOK || type == PacketType.PLAY_CLIENT_POSITION_LOOK;
        boolean ground = packet.readBoolean(0, false);
        if (look) {
            yaw = packet.readFloat(0, yaw);
            pitch = packet.readFloat(1, pitch);
            habits.look(pitch);
        }
        double x = packet.readDouble(0, 0.0D);
        double y = packet.readDouble(1, 0.0D);
        double z = packet.readDouble(2, 0.0D);
        if (answeringTeleport && type == PacketType.PLAY_CLIENT_POSITION_LOOK) {
            answeringTeleport = false;
            Step answer = new Step();
            answer.teleport = true;
            answer.moved = true;
            answer.x = x;
            answer.y = y;
            answer.z = z;
            answer.onGround = onGround;
            lastX = x;
            lastY = y;
            lastZ = z;
            double[] speed = teleports.pollFirst();
            if (speed != null) {
                answer.pushX = speed[0];
                answer.pushY = speed[1];
                answer.pushZ = speed[2];
            }
            emit(answer);
            return;
        }
        if (current.moved) {
            habits.again();
            finish();
        }
        holding |= ticking;
        onGround = ground;
        if (position) {
            current.moved = true;
            current.x = x;
            current.y = y;
            current.z = z;
        }
    }

    private void ride(PacketContainer packet) {
        Object at = find(packet, "Vec3");
        double[] to = at != null ? vector(at)
                : new double[] {packet.readDouble(0, 0.0D), packet.readDouble(1, 0.0D), packet.readDouble(2, 0.0D)};
        // Until the client has answered it, a correction by the server decides where the vehicle goes on from.
        rides.add(acked < rideFrom ? new double[] {to[0], to[1], to[2], 0.0D, 0.0D} : to);
        while (rides.size() > 200) {
            rides.poll();
        }
    }

    private void finish() {
        Step done = current;
        current = new Step();
        done.onGround = onGround;
        for (Act act : acting) {
            act.yaw = yaw;
            act.pitch = pitch;
            act.step = number + 1L;
            acts.add(act);
        }
        acting.clear();
        while (acts.size() > 64) {
            acts.poll();
        }
        done.overlapped = overlapped;
        if (done.moved) {
            lastX = done.x;
            lastY = done.y;
            lastZ = done.z;
        }
        // Another player may move before or after this one within the tick.
        overlapped = crowd.overlaps(lastX, lastY, lastZ);
        crowd.tick(acked);
        overlapped &= crowd.overlaps(lastX, lastY, lastZ);
        emit(done);
        holding = false;
    }

    private void attacked(int entity) {
        habits.hit(entity, entityId);
        Act act = begin(Act.Kind.ATTACK);
        if (act != null) {
            act.entity = entity;
            act.region = crowd.region(entity, acked);
        }
    }

    private void aimed(Act.Kind kind, Object position) {
        Act act = position == null ? null : begin(kind);
        if (act != null) {
            PacketContainer pos = new PacketContainer(PacketType.UNKNOWN, position);
            act.blockX = pos.readInt(0, 0);
            act.blockY = pos.readInt(1, 0);
            act.blockZ = pos.readInt(2, 0);
        }
    }

    /** The client acts before it moves, so it still stands where it last said; its look follows with the move. */
    private Act begin(Act.Kind kind) {
        if (!ticking || Double.isNaN(lastX) || acting.size() >= 32) {
            return null;
        }
        Act act = new Act(kind);
        act.x = lastX;
        act.y = lastY;
        act.z = lastZ;
        act.sprinting = sprint;
        act.rested = number - swung;
        acting.add(act);
        holding = true;
        return act;
    }

    private void count() {
        long now = System.nanoTime();
        allowance = Math.min(MOST_PILED_UP, allowance + (now - countedNanos) / 1.0E9D * PACKETS_PER_SECOND) - 1.0D;
        countedNanos = now;
        if (allowance < 0.0D) {
            allowance = MOST_PILED_UP / 2.0D;
            habits.flood();
        }
    }

    private void emit(Step step) {
        step.number = ++number;
        step.yaw = yaw;
        step.pitch = pitch;
        step.keys = keys;
        step.sprint = sprint;
        step.acked = acked;
        step.arrivedNanos = System.nanoTime();
        unevenNanos = Math.max(step.arrivedNanos - emittedNanos, unevenNanos * 0.95D);
        emittedNanos = step.arrivedNanos;
        step.provenNanos = provenNanos;
        if (!pushes.isEmpty()) {
            step.pushes = pushes;
            pushes = new ArrayList<>(2);
        }
        if (waiting.incrementAndGet() > MOST_WAITING) {
            waiting.decrementAndGet();
            overflowed = true;
            return;
        }
        steps.add(step);
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object message, ChannelPromise promise) throws Exception {
        boolean follow = false;
        try {
            follow = sent(message);
        } catch (RuntimeException unreadable) {
            overflowed = true;
        }
        super.write(ctx, message, promise);
        if (follow) {
            ping(ctx, false);
        }
    }

    /** Returns true when the client's answer matters, so a ping has to follow. */
    private boolean sent(Object message) {
        PacketType type = resolver.identify(message);
        crowd.sent(message, serial + 1L);
        switch (type) {
            case PLAY_SERVER_ENTITY_VELOCITY -> {
                PacketContainer packet = new PacketContainer(type, message);
                int moved = packet.readInt(0, -1);
                Object exact = find(packet, "Vec3");
                if (moved == ridden && moved != entityId) {
                    double[] v = exact != null ? vector(exact) : new double[] {packet.readInt(1, 0) / 8000.0D,
                            packet.readInt(2, 0) / 8000.0D, packet.readInt(3, 0) / 8000.0D};
                    rides.add(new double[] {v[0], v[1], v[2], 0.0D});
                    return false;
                }
                if (moved != entityId) {
                    return false;
                }
                if (exact == null) {
                    push(false, packet.readInt(1, 0) / 8000.0D, packet.readInt(2, 0) / 8000.0D,
                            packet.readInt(3, 0) / 8000.0D);
                } else {
                    double[] v = rounded(vector(exact));
                    push(false, v[0], v[1], v[2]);
                }
                return true;
            }
            case PLAY_SERVER_EXPLOSION -> {
                if (find(new PacketContainer(type, message), "Optional") instanceof Optional<?> kick
                        && kick.isPresent()) {
                    double[] v = vector(kick.get());
                    push(true, v[0], v[1], v[2]);
                    return true;
                }
            }
            case PLAY_SERVER_POSITION -> {
                Object change = find(new PacketContainer(type, message), "PositionMoveRotation");
                double[] speed = new double[3];
                if (change != null) {
                    PacketContainer parts = new PacketContainer(PacketType.UNKNOWN, change);
                    Object second = parts.fields().readSafely(1);
                    if (second != null && second.getClass().getSimpleName().equals("Vec3")) {
                        speed = vector(second);
                    }
                }
                teleports.addLast(speed);
            }
            case PLAY_SERVER_RESPAWN -> {
                respawnedNanos = System.nanoTime();
                habits.respawn(respawnedNanos);
                teleports.clear();
                crowd.clear();
                return true;
            }
            case PLAY_SERVER_BLOCK_CHANGE -> {
                PacketContainer packet = new PacketContainer(type, message);
                Object at = find(packet, "BlockPos");
                Object state = find(packet, "BlockState");
                if (at != null) {
                    PacketContainer pos = new PacketContainer(PacketType.UNKNOWN, at);
                    changed(pos.readInt(0, 0), pos.readInt(1, 0), pos.readInt(2, 0), state, false);
                }
            }
            case UNKNOWN -> {
                String name = message.getClass().getSimpleName();
                if (name.equals("ClientboundMoveVehiclePacket")) {
                    rideFrom = serial + 1L;
                    return true;
                }
                if (name.equals("ClientboundSetPlayerTeamPacket")) {
                    team(message);
                } else if (name.equals("ClientboundSectionBlocksUpdatePacket")) {
                    section(new PacketContainer(PacketType.UNKNOWN, message));
                } else if (name.equals("ClientboundBundlePacket")) {
                    boolean follow = false;
                    for (Object part : parts(message)) {
                        follow |= sent(part);
                    }
                    return follow;
                }
            }
            default -> {
            }
        }
        return false;
    }

    private void team(Object message) {
        if (!pushless && find(new PacketContainer(PacketType.UNKNOWN, message), "Optional") instanceof Optional<?> about
                && about.isPresent()) {
            // One of its parts is the collision rule: a constant or, in older versions, its name.
            String all = rule(new PacketContainer(PacketType.UNKNOWN, about.get()));
            pushless = all.contains("NEVER") || all.contains("PUSH_") || all.contains("never") || all.contains("push");
        }
    }

    private static String rule(PacketContainer owner) {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < owner.fields().size(); i++) {
            Object value = owner.fields().readSafely(i);
            if (value instanceof Enum<?> constant && constant.getDeclaringClass().getSimpleName().contains("Collision")) {
                text.append(constant.name());
            } else if (value instanceof String name && (name.equals("never") || name.startsWith("push"))) {
                text.append(name);
            }
        }
        return text.toString();
    }

    private void push(boolean add, double x, double y, double z) {
        pushes.add(new Step.Push(serial + 1L, add, x, y, z));
    }

    private void section(PacketContainer packet) {
        PacketContainer corner = null;
        short[] places = null;
        Object[] states = null;
        for (int i = 0; i < packet.fields().size(); i++) {
            Object value = packet.fields().readSafely(i);
            if (value instanceof short[] found) {
                places = found;
            } else if (value instanceof Object[] found) {
                states = found;
            } else if (value != null && value.getClass().getSimpleName().equals("SectionPos")) {
                corner = new PacketContainer(PacketType.UNKNOWN, value);
            }
        }
        if (corner == null || places == null || states == null) {
            return;
        }
        int x = corner.readInt(0, 0) << 4;
        int y = corner.readInt(1, 0) << 4;
        int z = corner.readInt(2, 0) << 4;
        for (int i = 0; i < places.length && i < states.length; i++) {
            int place = places[i];
            changed(x + (place >>> 8 & 15), y + (place & 15), z + (place >>> 4 & 15), states[i], false);
        }
    }

    private void touched(Object position, boolean digStart) {
        if (position != null) {
            PacketContainer pos = new PacketContainer(PacketType.UNKNOWN, position);
            changed(pos.readInt(0, 0), pos.readInt(1, 0), pos.readInt(2, 0), null, digStart);
        }
    }

    private void changed(int x, int y, int z, Object state, boolean digStart) {
        changes.add(new Change(x, y, z, state, digStart, System.nanoTime()));
    }

    // ── Reading game objects without compiling against them ──────────────────

    private static Object find(PacketContainer owner, String simpleName) {
        var fields = owner.fields();
        for (int i = 0; i < fields.size(); i++) {
            Object value = fields.readSafely(i);
            if (value == null) {
                continue;
            }
            for (Class<?> c = value.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                if (c.getSimpleName().equals(simpleName)) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String constant(PacketContainer packet, String part) {
        var fields = packet.fields();
        for (int i = 0; i < fields.size(); i++) {
            if (fields.readSafely(i) instanceof Enum<?> value && value.name().contains(part)) {
                return value.name();
            }
        }
        return "";
    }

    private static int keys(Object input) {
        if (input == null) {
            return 0;
        }
        PacketContainer pressed = new PacketContainer(PacketType.UNKNOWN, input);
        int keys = 0;
        for (int i = 0; i < 6; i++) {
            if (pressed.readBoolean(i, false)) {
                keys |= 1 << i;
            }
        }
        return keys;
    }

    private static double[] vector(Object vec3) {
        PacketContainer parts = new PacketContainer(PacketType.UNKNOWN, vec3);
        return new double[] {parts.readDouble(0, 0.0D), parts.readDouble(1, 0.0D), parts.readDouble(2, 0.0D)};
    }

    /** Entity velocity travels as 15 bits per axis under a shared whole scale. */
    static double[] rounded(double[] v) {
        double most = Math.max(Math.abs(v[0]), Math.max(Math.abs(v[1]), Math.abs(v[2])));
        if (!(most >= 3.051944088384301E-5D)) {
            return new double[3];
        }
        double scale = Math.ceil(most);
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            long packed = Math.round((v[i] / scale * 0.5D + 0.5D) * 32766.0D);
            out[i] = (Math.min(packed & 32767L, 32766.0D) * 2.0D / 32766.0D - 1.0D) * scale;
        }
        return out;
    }

    private static Collection<?> parts(Object bundle) {
        var fields = new PacketContainer(PacketType.UNKNOWN, bundle).fields();
        for (int i = 0; i < fields.size(); i++) {
            Object value = fields.readSafely(i);
            if (value instanceof Collection<?> parts) {
                return parts;
            }
            if (value instanceof Iterable<?> parts) {
                List<Object> all = new ArrayList<>();
                parts.forEach(all::add);
                return all;
            }
        }
        return List.of();
    }
}
