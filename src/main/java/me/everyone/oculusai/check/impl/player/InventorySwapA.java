package me.everyone.oculusai.check.impl.player;

import java.util.Locale;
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
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/**
 * InventorySwap (A) — Detects silent slot swaps (A->B->action->A within 1 tick / <35ms),
 * sub-tick multi-slot spam, slot switching while actively using an item, and using items without matching held slot.
 */
public final class InventorySwapA extends PacketCheck {

    private static final long SILENT_SWAP_WINDOW_MS = 35L;

    public InventorySwapA(OculusAI plugin) {
        super(plugin, CheckCategory.PLAYER, "InventorySwap", "A");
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
        PacketFrame.Kind kind = frame.kind();
        if (kind == PacketFrame.Kind.ATTACK || kind == PacketFrame.Kind.INTERACT
                || kind == PacketFrame.Kind.BLOCK_PLACE || kind == PacketFrame.Kind.USE_ITEM) {
            state.markActionSinceSlotSwitch();
            return null;
        }
        if (kind != PacketFrame.Kind.HELD_ITEM_SLOT) {
            return null;
        }

        int newSlot = frame.intValue();
        if (newSlot < 0 || newSlot > 8) {
            return null;
        }

        long now = System.currentTimeMillis();
        int prevPrevSlot = state.swapPrevSlot();
        int currentBefore = state.swapCurrentSlot();
        boolean hadAction = state.actionSinceSlotSwitch();
        long elapsed = now - state.lastSlotSwitchMs();

        int switchesThisTick = state.recordSlotSwitch(newSlot, now, frame.serverTick());

        if (state.isExemptMovement()) {
            return null;
        }

        // 1. Classic silent swap: switched A -> B, performed action (attack/use/place), switched right back to A (< 35ms)
        if (hadAction && prevPrevSlot >= 0 && newSlot == prevPrevSlot && currentBefore != newSlot
                && elapsed >= 0L && elapsed < SILENT_SWAP_WINDOW_MS) {
            return flagImmediate(
                    data,
                    tracker,
                    String.format(Locale.US, "silent_swap %d->%d->%d dt=%dms",
                            prevPrevSlot, currentBefore, newSlot, elapsed),
                    true,
                    false
            );
        }

        // 2. Rapid sub-tick multi-slot spam (>= 3 HELD_ITEM_SLOT packets in one server tick)
        if (switchesThisTick >= 3) {
            return flag(
                    data,
                    tracker,
                    1.0D,
                    "rapid_swap count=" + switchesThisTick + "/tick",
                    false,
                    false
            );
        }

        reward(data, tracker);
        return null;
    }

    /**
     * Checks whether the player used/interacted with an item that does not match their server-tracked held slot
     * (e.g. using an item without swapping to its slot first).
     */
    public FlagContext checkItemUseMatchesSlot(
            Player player,
            PlayerData data,
            CheckState state,
            EquipmentSlot hand,
            ItemStack usedItem,
            ViolationTracker tracker
    ) {
        if (player == null || usedItem == null || usedItem.getType() == Material.AIR || state.isExemptMovement()) {
            return null;
        }
        state.markActionSinceSlotSwitch();

        // Check if player switched slots while actively consuming/charging an item and fired an interact
        int trackedSlot = state.lastHeldSlot();
        if (hand == EquipmentSlot.HAND && trackedSlot >= 0 && trackedSlot <= 8) {
            int serverSlot = player.getInventory().getHeldItemSlot();
            if (trackedSlot != serverSlot) {
                ItemStack trackedStack = player.getInventory().getItem(trackedSlot);
                Material trackedMat = trackedStack == null ? Material.AIR : trackedStack.getType();
                if (trackedMat != usedItem.getType()) {
                    return flag(
                            data,
                            tracker,
                            1.0D,
                            "use_without_swap tracked=" + trackedSlot + "(" + trackedMat.name().toLowerCase(Locale.ROOT)
                                    + ") used=" + usedItem.getType().name().toLowerCase(Locale.ROOT),
                            true,
                            false
                    );
                }
            }
        }
        return null;
    }
}
