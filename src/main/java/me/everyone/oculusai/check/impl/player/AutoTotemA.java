package me.everyone.oculusai.check.impl.player;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * AutoTotem (A) — Detects instant (< 65ms) totem re-equipping into offhand right after a totem pop.
 */
public final class AutoTotemA extends PacketCheck {

    private static final long MIN_HUMAN_SWAP_MS = 65L;

    public AutoTotemA(OculusAI plugin) {
        super(plugin, CheckCategory.PLAYER, "AutoTotem", "A");
    }

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public boolean defaultEnabled() {
        return false;
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.5D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.3D;
    }

    @Override
    public int defaultMaxVl() {
        return 6;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        return null;
    }

    public FlagContext checkTotemEquip(
            PlayerData data,
            CheckState state,
            ItemStack item,
            ViolationTracker tracker
    ) {
        if (item == null || item.getType() != Material.TOTEM_OF_UNDYING) {
            return null;
        }
        long poppedAt = state.lastTotemPopMs();
        if (poppedAt <= 0L) {
            return null;
        }
        long elapsed = System.currentTimeMillis() - poppedAt;
        if (elapsed >= 0L && elapsed < MIN_HUMAN_SWAP_MS) {
            return flag(
                    data,
                    tracker,
                    1.0D,
                    "autototem swap=" + elapsed + "ms",
                    false,
                    false
            );
        }
        reward(data, tracker);
        return null;
    }
}
