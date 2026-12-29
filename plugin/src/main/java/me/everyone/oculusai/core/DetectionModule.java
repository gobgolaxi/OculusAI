package me.everyone.oculusai.core;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Alerts;
import me.everyone.oculusai.check.Checks;
import me.everyone.oculusai.check.Mitigation;
import me.everyone.oculusai.check.punishment.BanCounter;
import me.everyone.oculusai.check.punishment.Punishments;
import me.everyone.oculusai.detection.aim.AimDetection;
import me.everyone.oculusai.detection.crystal.CrystalDetection;
import me.everyone.oculusai.detection.crystal.Crystals;
import me.everyone.oculusai.storage.CrystalDataset;

public final class DetectionModule {

    private final Alerts alerts;
    private final BanCounter banCounter;
    private final Punishments punishments;
    private final Mitigation mitigation;
    private final Checks checks;
    private final AimDetection detection;
    private final Crystals crystals;
    private final CrystalDataset crystalData;

    public DetectionModule(OculusAI plugin, CoreRuntime runtime) {
        this.alerts = runtime.register(new Alerts(plugin));
        this.banCounter = runtime.register(new BanCounter(plugin));
        this.punishments = runtime.register(new Punishments(plugin));
        this.mitigation = runtime.register(new Mitigation(plugin));
        this.checks = runtime.register(new Checks(plugin));
        this.detection = runtime.register(new AimDetection(plugin));
        this.crystals = runtime.register(new Crystals(plugin));
        this.crystalData = runtime.register(new CrystalDataset(plugin));
        runtime.register(new CrystalDetection(plugin));
        runtime.register(new me.everyone.oculusai.movement.Simulation(plugin));
    }

    public Alerts alerts() {
        return alerts;
    }

    public BanCounter banCounter() {
        return banCounter;
    }

    public Punishments punishments() {
        return punishments;
    }

    public Mitigation mitigation() {
        return mitigation;
    }

    public Checks checks() {
        return checks;
    }

    public AimDetection detection() {
        return detection;
    }

    public Crystals crystals() {
        return crystals;
    }

    public CrystalDataset crystalData() {
        return crystalData;
    }
}
