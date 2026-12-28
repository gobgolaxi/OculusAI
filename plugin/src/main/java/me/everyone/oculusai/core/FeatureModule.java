package me.everyone.oculusai.core;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.Commands;
import me.everyone.oculusai.mod.ModService;
import me.everyone.oculusai.network.Updater;
import me.everyone.oculusai.npc.Npcs;
import me.everyone.oculusai.npc.arena.TestServer;
import me.everyone.oculusai.packet.CrystalPackets;
import me.everyone.oculusai.packet.PacketBridge;
import me.everyone.oculusai.storage.ModNotesStore;
import me.everyone.oculusai.storage.replay.ReplayRecorder;
import me.everyone.oculusai.ui.ResourcePack;
import me.everyone.oculusai.ui.Ui;

public final class FeatureModule {

    private final ModNotesStore modNotes;
    private final ModService mod;
    private final Ui ui;
    private final ResourcePack resourcePack;
    private final PacketBridge packets;
    private final Commands commands;
    private final Npcs npcs;
    private final ReplayRecorder replays;
    private final TestServer testServer;
    private final Updater updater;

    public FeatureModule(OculusAI plugin, CoreRuntime runtime, Runnable readBuild) {
        this.modNotes = runtime.register(new ModNotesStore(plugin));
        this.mod = runtime.register(new ModService(plugin));
        this.ui = runtime.register(new Ui(plugin));
        this.resourcePack = runtime.register(new ResourcePack(plugin));
        this.packets = runtime.register(new PacketBridge(plugin));
        runtime.register(new CrystalPackets(plugin));
        this.commands = runtime.register(new Commands(plugin));
        this.npcs = runtime.register(new Npcs(plugin));
        this.replays = runtime.register(new ReplayRecorder(plugin));
        this.testServer = runtime.register(new TestServer(plugin));
        readBuild.run();
        this.updater = runtime.register(new Updater(plugin));
    }

    public ModNotesStore modNotes() {
        return modNotes;
    }

    public ModService mod() {
        return mod;
    }

    public Ui ui() {
        return ui;
    }

    public ResourcePack resourcePack() {
        return resourcePack;
    }

    public PacketBridge packets() {
        return packets;
    }

    public Commands commands() {
        return commands;
    }

    public Npcs npcs() {
        return npcs;
    }

    public ReplayRecorder replays() {
        return replays;
    }

    public TestServer testServer() {
        return testServer;
    }

    public Updater updater() {
        return updater;
    }
}
