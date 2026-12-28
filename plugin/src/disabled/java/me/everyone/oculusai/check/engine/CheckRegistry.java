package me.everyone.oculusai.check.engine;

import me.everyone.oculusai.check.engine.physics.SimulationEngine;
import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsA;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsB;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsC;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsD;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsE;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsF;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsG;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsH;
import me.everyone.oculusai.check.impl.combat.CombatAngleA;
import me.everyone.oculusai.check.impl.combat.CombatCriticalsA;
import me.everyone.oculusai.check.impl.combat.CombatReachA;
import me.everyone.oculusai.check.impl.combat.CombatHitboxA;
import me.everyone.oculusai.check.impl.combat.CombatWallA;
import me.everyone.oculusai.check.impl.packetorder.PacketLagA;
import me.everyone.oculusai.check.impl.packetorder.PacketOrderA;
import me.everyone.oculusai.check.impl.packetorder.PacketOrderB;
import me.everyone.oculusai.check.impl.packetorder.PacketOrderC;
import me.everyone.oculusai.check.impl.player.AutoTotemA;
import me.everyone.oculusai.check.impl.player.InventoryMoveA;
import me.everyone.oculusai.check.impl.player.InventorySwapA;
import me.everyone.oculusai.check.impl.player.ItemDelayA;
import me.everyone.oculusai.check.impl.simulation.SimulationA;

/** Published as one snapshot on enable and reload. Dispatch arrays are read-only. */
final class CheckRegistry {
    static final CheckRegistry EMPTY = new CheckRegistry();
    final List<PacketCheck> all;
    final BadPacketsE badPacketsE;
    final BadPacketsF badPacketsF;
    final BadPacketsH badPacketsH;
    final CombatWallA combatWallA;
    final CombatReachA combatReachA;
    final CombatHitboxA combatHitboxA;
    final InventoryMoveA inventoryMoveA;
    final InventorySwapA inventorySwapA;
    final ItemDelayA itemDelayA;
    final AutoTotemA autoTotemA;
    final SimulationA simulationCheck;
    final PacketCheck[] allChecksArr;
    final PacketCheck[] orderChecksArr;
    final PacketCheck[] nonOrderChecksArr;
    final PacketCheck[] badPacketChecksArr;

    private CheckRegistry() {
        all = List.of();
        badPacketsE = null;
        badPacketsF = null;
        badPacketsH = null;
        combatWallA = null;
        combatReachA = null;
        combatHitboxA = null;
        inventoryMoveA = null;
        inventorySwapA = null;
        itemDelayA = null;
        autoTotemA = null;
        simulationCheck = null;
        allChecksArr = new PacketCheck[0];
        orderChecksArr = new PacketCheck[0];
        nonOrderChecksArr = new PacketCheck[0];
        badPacketChecksArr = new PacketCheck[0];
    }

    CheckRegistry(OculusAI plugin, SimulationEngine simulation) {
        List<PacketCheck> checks = new ArrayList<>();
        // BadPackets
        checks.add(new BadPacketsA(plugin));
        checks.add(new BadPacketsB(plugin));
        checks.add(new BadPacketsC(plugin));
        checks.add(new BadPacketsD(plugin));
        badPacketsE = new BadPacketsE(plugin);
        checks.add(badPacketsE);
        badPacketsF = new BadPacketsF(plugin);
        checks.add(badPacketsF);
        checks.add(new BadPacketsG(plugin));
        badPacketsH = new BadPacketsH(plugin);
        checks.add(badPacketsH);
        // PacketOrder
        checks.add(new PacketOrderA(plugin));
        checks.add(new PacketOrderB(plugin));
        checks.add(new PacketOrderC(plugin));
        checks.add(new PacketLagA(plugin));
        // Combat
        checks.add(new CombatAngleA(plugin));
        checks.add(new CombatCriticalsA(plugin));
        combatReachA = new CombatReachA(plugin);
        checks.add(combatReachA);
        combatHitboxA = new CombatHitboxA(plugin);
        checks.add(combatHitboxA);
        combatWallA = new CombatWallA(plugin);
        checks.add(combatWallA);
        // Player
        inventoryMoveA = new InventoryMoveA(plugin);
        checks.add(inventoryMoveA);
        inventorySwapA = new InventorySwapA(plugin);
        checks.add(inventorySwapA);
        itemDelayA = new ItemDelayA(plugin);
        checks.add(itemDelayA);
        autoTotemA = new AutoTotemA(plugin);
        checks.add(autoTotemA);
        // Simulation (single unified strict movement/gravity simulation check)
        simulationCheck = new SimulationA(plugin, simulation);
        checks.add(simulationCheck);

        // Build pre-split arrays for zero-allocation hot-path dispatch
        List<PacketCheck> orderList = new ArrayList<>();
        List<PacketCheck> nonOrderList = new ArrayList<>();
        List<PacketCheck> badList = new ArrayList<>();
        for (PacketCheck c : checks) {
            if (c.category() == CheckCategory.PACKET_ORDER) {
                orderList.add(c);
            } else {
                nonOrderList.add(c);
            }
            if (c.category() == CheckCategory.BAD_PACKETS) {
                badList.add(c);
            }
        }
        all = List.copyOf(checks);
        allChecksArr = checks.toArray(PacketCheck[]::new);
        orderChecksArr = orderList.toArray(PacketCheck[]::new);
        nonOrderChecksArr = nonOrderList.toArray(PacketCheck[]::new);
        badPacketChecksArr = badList.toArray(PacketCheck[]::new);
    }
}
