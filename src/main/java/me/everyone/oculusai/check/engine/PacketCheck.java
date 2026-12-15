package me.everyone.oculusai.check.engine;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

public abstract class PacketCheck implements Check {

    protected final OculusAI plugin;
    private final CheckCategory category;
    private final String typeName;
    private final String subType;
    private final String id;

    protected PacketCheck(OculusAI plugin, CheckCategory category, String typeName, String subType) {
        this.plugin = plugin;
        this.category = category;
        this.typeName = typeName;
        this.subType = subType;
        this.id = (typeName + "_" + subType).toLowerCase();
    }

    @Override
    public final String id() {
        return id;
    }

    public final CheckCategory category() {
        return category;
    }

    public final String typeName() {
        return typeName;
    }

    public final String subType() {
        return subType;
    }

    public final String displayName() {
        return typeName + " (" + subType + ")";
    }

    @Override
    public String enabledPath() {
        return "checks." + category.key() + "." + id + ".enabled";
    }

    public boolean enabled() {
        return plugin.getConfig().getBoolean(enabledPath(), defaultEnabled());
    }

    public boolean defaultEnabled() {
        return true;
    }

    public boolean experimental() {
        return false;
    }

    public int defaultMaxVl() {
        return 10;
    }

    public double defaultBufferThreshold() {
        return 1.0D;
    }

    public double defaultBufferCap() {
        return Math.max(4.0D, defaultBufferThreshold() * 2.5D);
    }

    public double defaultBufferDecay() {
        return 0.25D;
    }

    @Override
    public boolean testOnly() {
        return experimental();
    }

    public abstract FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    );

    protected final FlagContext flag(
            PlayerData data,
            ViolationTracker tracker,
            double bufferGain,
            String detail,
            boolean cancel,
            boolean setback
    ) {
        return flagWithSetback(
                data,
                tracker,
                bufferGain,
                detail,
                cancel,
                setback ? FlagContext.SetbackMode.HORIZONTAL : FlagContext.SetbackMode.NONE,
                0.0D
        );
    }

    protected final FlagContext flagWithSetback(
            PlayerData data,
            ViolationTracker tracker,
            double bufferGain,
            String detail,
            boolean cancel,
            FlagContext.SetbackMode setbackMode,
            double predictedDy
    ) {
        double buf = tracker.addBuffer(data.uuid(), id, bufferGain, defaultBufferCap());
        if (buf < defaultBufferThreshold()) {
            return null;
        }
        int vl = tracker.incrementVl(data.uuid(), id);
        return new FlagContext(
                id,
                category,
                displayName(),
                vl,
                defaultMaxVl(),
                buf,
                detail,
                cancel,
                setbackMode,
                predictedDy,
                experimental()
        );
    }

    protected final FlagContext flagImmediate(
            PlayerData data,
            ViolationTracker tracker,
            String detail,
            boolean cancel,
            boolean setback
    ) {
        int vl = tracker.incrementVl(data.uuid(), id);
        return new FlagContext(
                id,
                category,
                displayName(),
                vl,
                defaultMaxVl(),
                defaultBufferThreshold(),
                detail,
                cancel,
                setback ? FlagContext.SetbackMode.HORIZONTAL : FlagContext.SetbackMode.NONE,
                0.0D,
                experimental(),
                false
        );
    }

    protected final FlagContext flagInstantKick(
            PlayerData data,
            ViolationTracker tracker,
            String detail
    ) {
        int vl = tracker.incrementVl(data.uuid(), id);
        return new FlagContext(
                id,
                category,
                displayName(),
                vl,
                1,
                defaultBufferThreshold(),
                detail,
                true,
                FlagContext.SetbackMode.NONE,
                0.0D,
                false,
                true
        );
    }

    protected final void reward(PlayerData data, ViolationTracker tracker) {
        tracker.decayBuffer(data.uuid(), id, defaultBufferDecay());
    }
}
