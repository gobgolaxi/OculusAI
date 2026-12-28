package me.everyone.oculusai;

import java.util.Properties;
import me.everyone.oculusai.check.Alerts;
import me.everyone.oculusai.check.Checks;
import me.everyone.oculusai.check.Mitigation;
import me.everyone.oculusai.check.punishment.BanCounter;
import me.everyone.oculusai.check.punishment.Punishments;
import me.everyone.oculusai.command.Commands;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.config.Configuration;
import me.everyone.oculusai.config.HudConfig;
import me.everyone.oculusai.config.Language;
import me.everyone.oculusai.config.Themes;
import me.everyone.oculusai.core.CoreRuntime;
import me.everyone.oculusai.core.DetectionModule;
import me.everyone.oculusai.core.FeatureModule;
import me.everyone.oculusai.core.Platform;
import me.everyone.oculusai.core.threading.AsyncWorker;
import me.everyone.oculusai.core.threading.MainThread;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.detection.aim.AimDetection;
import me.everyone.oculusai.mod.ModService;
import me.everyone.oculusai.network.ApiClient;
import me.everyone.oculusai.network.Network;
import me.everyone.oculusai.network.Updater;
import me.everyone.oculusai.network.UploadQueue;
import me.everyone.oculusai.npc.Npcs;
import me.everyone.oculusai.npc.arena.TestServer;
import me.everyone.oculusai.packet.PacketBridge;
import me.everyone.oculusai.player.Bypass;
import me.everyone.oculusai.player.PlayerRegistry;
import me.everyone.oculusai.player.Players;
import me.everyone.oculusai.player.SetupNotifier;
import me.everyone.oculusai.player.combat.EntityTracker;
import me.everyone.oculusai.storage.CrystalDataset;
import me.everyone.oculusai.storage.DatasetStore;
import me.everyone.oculusai.storage.HistoryStore;
import me.everyone.oculusai.storage.ModNotesStore;
import me.everyone.oculusai.storage.Storage;
import me.everyone.oculusai.storage.replay.ReplayRecorder;
import me.everyone.oculusai.ui.Hud;
import me.everyone.oculusai.ui.Menus;
import me.everyone.oculusai.ui.Monitor;
import me.everyone.oculusai.ui.ResourcePack;
import me.everyone.oculusai.ui.Ui;
import me.everyone.oculusai.ui.menu.tools.LogsMenu;
import org.bukkit.plugin.java.JavaPlugin;

public final class OculusAI extends JavaPlugin {

    private CoreRuntime runtime;
    private Configuration configuration;
    private Network network;
    private Players players;
    private Bypass bypass;
    private Storage storage;
    private DetectionModule detectionModule;
    private FeatureModule featureModule;
    private final LogsMenu.Buffer errorLogs = new LogsMenu.Buffer();

    private String buildVersion = "";
    private String buildFlavour = "";

    @Override
    public void onEnable() {
        getLogger().addHandler(errorLogs);
        saveDefaultConfig();
        if (!me.everyone.oculusai.core.PacketApiBootstrap.ensureLoaded(this)) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        runtime = new CoreRuntime(this);
        if (!me.everyone.packetapi.PacketAPI.isInitialized()) {
            me.everyone.packetapi.PacketAPI.init(this);
        }
        applyPacketBackend();
        registerServices();

        try {
            runtime.enableAll();
        } catch (Throwable failure) {
            runtime.abortEnable();
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        printBanner();
    }

    public void applyPacketBackend() {
        if (!me.everyone.packetapi.PacketAPI.isInitialized()) {
            return;
        }
        try {
            String raw = getConfig().getString("packets.backend", "packetapi");
            me.everyone.packetapi.PacketBackend wanted = me.everyone.packetapi.PacketBackend.parse(raw);
            me.everyone.packetapi.PacketManager pm = me.everyone.packetapi.PacketAPI.get();
            if (wanted == me.everyone.packetapi.PacketBackend.PROTOCOLLIB) {
                if (!pm.setBackend(me.everyone.packetapi.PacketBackend.PROTOCOLLIB)) {
                    getLogger().warning("packets.backend=protocollib requested, but ProtocolLib is not installed; using PacketAPI.");
                }
            } else {
                pm.setBackend(me.everyone.packetapi.PacketBackend.NATIVE);
            }
        } catch (NoSuchMethodError | NoClassDefFoundError outdatedPacketApi) {
            getLogger().warning("Installed OculusPacketAPI is outdated; restart server once to activate ProtocolLib backend switching.");
        }
    }

    private void registerServices() {
        configuration = runtime.register(new Configuration(this));
        network = runtime.register(new Network(this));
        players = runtime.register(new Players(this));
        bypass = runtime.register(new Bypass(this));
        storage = runtime.register(new Storage(this));
        detectionModule = new DetectionModule(this, runtime);
        featureModule = new FeatureModule(this, runtime, this::readBuild);
    }

    private static final String[] BANNER = {
            "  ___                _                 _     ___",
            " / _ \\   ___  _   _ | | _   _  ___    / \\   |_ _|",
            "| | | | / __|| | | || || | | |/ __|  / _ \\   | |",
            "| |_| || (__ | |_| || || |_| |\\__ \\ / ___ \\  | |",
            " \\___/  \\___| \\__,_||_| \\__,_||___//_/   \\_\\|___|",
    };

    private void printBanner() {
        org.bukkit.command.CommandSender console = getServer().getConsoleSender();
        Themes.Theme theme = theme() == null ? null : theme().current();
        String from = theme == null ? "#3983FF" : theme.primary();
        String to = theme == null ? "#45DAFF" : theme.secondary();
        console.sendMessage("");
        for (String line : BANNER) {
            console.sendMessage(me.everyone.oculusai.core.text.Msg.parse(
                    "<gradient:" + from + ":" + to + ">" + line + "</gradient>"));
        }
        String version = buildVersion.isEmpty() ? getDescription().getVersion() : buildVersion;
        console.sendMessage(me.everyone.oculusai.core.text.Msg.parse(
                "<white>  AI anticheat <dark_gray>| <white>v" + version
                        + (buildFlavour.isEmpty() ? "" : " <dark_gray>(" + buildFlavour + ")")
                        + " <dark_gray>| <white>service " + config().apiUrl()));
        console.sendMessage("");
    }

    @Override
    public void onDisable() {
        getLogger().removeHandler(errorLogs);
        if (runtime != null) {
            runtime.shutdown();
        }
    }

    public void reloadEverything() {
        reloadConfig();
        runtime.reloadAll();
    }

    public String buildVersion() {
        return buildVersion;
    }

    public String buildFlavour() {
        return buildFlavour;
    }

    public java.nio.file.Path pluginJar() {
        java.io.File file = getFile();
        return file == null ? null : file.toPath();
    }

    private void readBuild() {
        Properties properties = new Properties();
        try (java.io.InputStream in = getResource("build.properties")) {
            if (in != null) {
                properties.load(in);
            }
        } catch (java.io.IOException unreadable) {
            getLogger().warning("Could not read build.properties: " + unreadable.getMessage());
        }
        buildVersion = properties.getProperty("version", getDescription().getVersion()).trim();
        buildFlavour = properties.getProperty("flavour", "").trim();
    }

    public ReplayRecorder replays() { return featureModule.replays(); }
    public TickLoop ticks() { return runtime.ticks(); }
    public AsyncWorker worker() { return runtime.worker(); }
    public MainThread mainThread() { return runtime.mainThread(); }
    public Platform platform() { return runtime.platform(); }

    public Configuration configuration() { return configuration; }
    public Config config() { return configuration.settings(); }
    public Language lang() { return configuration.language(); }
    public Themes theme() { return configuration.theme(); }
    public HudConfig hudConfig() { return configuration.hud(); }

    public Network network() { return network; }
    public ApiClient api() { return network.api(); }
    public UploadQueue uploads() { return network.uploads(); }

    public Players players() { return players; }
    public PlayerRegistry data() { return players.registry(); }
    public Bypass bypass() { return bypass; }
    public EntityTracker tracker() { return players.tracker(); }
    public SetupNotifier setup() { return players.setup(); }

    public Storage storage() { return storage; }
    public DatasetStore datasets() { return storage.datasets(); }
    public CrystalDataset crystalData() { return detectionModule.crystalData(); }
    public HistoryStore history() { return storage.history(); }

    public Ui ui() { return featureModule.ui(); }
    public Hud displays() { return featureModule.ui().hud(); }
    public Monitor monitors() { return featureModule.ui().monitor(); }
    public void openErrorLogs(org.bukkit.entity.Player player) { new LogsMenu(this, player, errorLogs).open(); }
    public Menus menus() { return featureModule.ui().menus(); }

    public Punishments punishments() { return detectionModule.punishments(); }
    public Mitigation mitigation() { return detectionModule.mitigation(); }
    public BanCounter banCounter() { return detectionModule.banCounter(); }
    public Alerts alerts() { return detectionModule.alerts(); }
    public Checks checks() { return detectionModule.checks(); }
    public AimDetection detection() { return detectionModule.detection(); }

    public ModNotesStore modNotes() { return featureModule.modNotes(); }
    public ModService mod() { return featureModule.mod(); }
    public PacketBridge packets() { return featureModule.packets(); }
    public Commands commands() { return featureModule.commands(); }
    public Npcs npcs() { return featureModule.npcs(); }
    public ResourcePack resourcePack() { return featureModule.resourcePack(); }
    public TestServer testServer() { return featureModule.testServer(); }
    public Updater updates() { return featureModule.updater(); }
}
