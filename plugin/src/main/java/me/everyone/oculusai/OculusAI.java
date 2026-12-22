package me.everyone.oculusai;

import java.util.Properties;
import me.everyone.oculusai.check.Alerts;
import me.everyone.oculusai.check.Checks;
import me.everyone.oculusai.check.Mitigation;
import me.everyone.oculusai.command.Commands;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.config.Configuration;
import me.everyone.oculusai.config.HudConfig;
import me.everyone.oculusai.config.Language;
import me.everyone.oculusai.config.Themes;
import me.everyone.oculusai.core.threading.AsyncWorker;
import me.everyone.oculusai.core.threading.MainThread;
import me.everyone.oculusai.core.Platform;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.ServiceHost;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.detection.aim.AimDetection;
import me.everyone.oculusai.npc.arena.TestServer;
import me.everyone.oculusai.network.ApiClient;
import me.everyone.oculusai.network.Network;
import me.everyone.oculusai.network.UploadQueue;
import me.everyone.oculusai.npc.Npcs;
import me.everyone.oculusai.packet.PacketBridge;
import me.everyone.oculusai.player.Bypass;
import me.everyone.oculusai.player.combat.EntityTracker;
import me.everyone.oculusai.player.PlayerRegistry;
import me.everyone.oculusai.player.Players;
import me.everyone.oculusai.player.SetupNotifier;
import me.everyone.oculusai.check.punishment.BanCounter;
import me.everyone.oculusai.check.punishment.Punishments;
import me.everyone.oculusai.storage.replay.ReplayRecorder;
import me.everyone.oculusai.storage.DatasetStore;
import me.everyone.oculusai.storage.HistoryStore;
import me.everyone.oculusai.storage.Storage;
import me.everyone.oculusai.ui.Hud;
import me.everyone.oculusai.ui.Menus;
import me.everyone.oculusai.ui.menu.tools.LogsMenu;
import me.everyone.oculusai.ui.Monitor;
import me.everyone.oculusai.ui.Ui;
import me.everyone.oculusai.network.Updater;
import org.bukkit.plugin.java.JavaPlugin;

public final class OculusAI extends JavaPlugin {

    private ServiceHost host;
    private AsyncWorker worker;
    private MainThread mainThread;
    private Platform platform;
    private TickLoop ticks;

    private Configuration configuration;
    private Network network;
    private Players players;
    private Bypass bypass;
    private Storage storage;
    private Ui ui;
    private me.everyone.oculusai.ui.ResourcePack resourcePack;
    private Alerts alerts;
    private Punishments punishments;
    private Mitigation mitigation;
    private BanCounter banCounter;
    private Checks checks;
    private me.everyone.oculusai.check.engine.PacketCheckPipeline packetChecks;
    private AimDetection detection;
    private me.everyone.oculusai.detection.crystal.Crystals crystals;
    private me.everyone.oculusai.storage.CrystalDataset crystalData;
    private me.everyone.oculusai.detection.sentinel.SentinelTracker sentinel;
    private me.everyone.oculusai.storage.SentinelDataset sentinelData;
    private me.everyone.oculusai.storage.ModNotesStore modNotes;
    private me.everyone.oculusai.mod.ModService mod;
    private PacketBridge packets;
    private Commands commands;
    private final LogsMenu.Buffer errorLogs = new LogsMenu.Buffer();
    private Npcs npcs;
    private ReplayRecorder replays;
    private TestServer testServer;
    private Updater updater;

    private String buildVersion = "";
    private String buildFlavour = "";
    private boolean running;

    @Override
    public void onEnable() {
        getLogger().addHandler(errorLogs);
        saveDefaultConfig();
        if (!me.everyone.oculusai.core.PacketApiBootstrap.ensureLoaded(this)) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        initializeRuntime();
        if (!me.everyone.packetapi.PacketAPI.isInitialized()) {
            me.everyone.packetapi.PacketAPI.init(this);
        }
        applyPacketBackend();
        registerServices();

        try {
            host.enableAll();
            running = true;
        } catch (Throwable failure) {
            host.clear();
            worker.shutdown();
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

    private void initializeRuntime() {
        host = new ServiceHost(getLogger());
        worker = new AsyncWorker(getLogger());
        mainThread = new MainThread(this);
        platform = new Platform(this);
        if (platform.folia()) {
            getLogger().info("Folia detected: everything runs, per region."
                    + " Holograms, the manikin, the test arena and staff spectating are"
                    + " scheduled per entity and per region instead of reading across"
                    + " boundaries. Three things differ by necessity: a wall-check verdict"
                    + " arrives a tick after the hit instead of cancelling it, replay"
                    + " terrain stops at the suspect's own region, and the test arena has"
                    + " no sidebar because Folia has no scoreboards. The arena also has to"
                    + " be the server's own world - Folia cannot create one while running.");
        }
    }

    private void registerServices() {
        ticks = register(new TickLoop(this));
        configuration = register(new Configuration(this));
        network = register(new Network(this));
        players = register(new Players(this));
        bypass = register(new Bypass(this));
        storage = register(new Storage(this));
        alerts = register(new Alerts(this));
        banCounter = register(new BanCounter(this));
        punishments = register(new Punishments(this));
        mitigation = register(new Mitigation(this));
        checks = register(new Checks(this));
        packetChecks = register(new me.everyone.oculusai.check.engine.PacketCheckPipeline(this));
        detection = register(new AimDetection(this));
        crystals = register(new me.everyone.oculusai.detection.crystal.Crystals(this));
        crystalData = register(new me.everyone.oculusai.storage.CrystalDataset(this));
        register(new me.everyone.oculusai.detection.crystal.CrystalDetection(this));
        sentinel = register(new me.everyone.oculusai.detection.sentinel.SentinelTracker(this));
        sentinelData = register(new me.everyone.oculusai.storage.SentinelDataset(this));
        modNotes = register(new me.everyone.oculusai.storage.ModNotesStore(this));
        mod = register(new me.everyone.oculusai.mod.ModService(this));
        ui = register(new Ui(this));
        resourcePack = register(new me.everyone.oculusai.ui.ResourcePack(this));
        packets = register(new PacketBridge(this));
        register(new me.everyone.oculusai.packet.CrystalPackets(this));
        commands = register(new Commands(this));
        npcs = register(new Npcs(this));
        replays = register(new ReplayRecorder(this));
        testServer = register(new TestServer(this));
        readBuild();
        updater = register(new Updater(this));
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
        String from = theme == null ? "#8e7bff" : theme.primary();
        String to = theme == null ? "#38bdf8" : theme.secondary();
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
        if (running && host != null) {
            host.disableAll();
        }
        running = false;
        if (host != null) {
            host.clear();
        }
        if (worker != null) {
            worker.shutdown();
        }
    }

    public void reloadEverything() {
        reloadConfig();
        host.reloadAll();
    }

    private <T extends Service> T register(T service) {
        return host.add(service);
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

    public ReplayRecorder replays() {
        return replays;
    }

    public TickLoop ticks() {
        return ticks;
    }

    public AsyncWorker worker() {
        return worker;
    }

    public MainThread mainThread() {
        return mainThread;
    }

    public Platform platform() {
        return platform;
    }

    public Configuration configuration() {
        return configuration;
    }

    public Config config() {
        return configuration.settings();
    }

    public Language lang() {
        return configuration.language();
    }

    public Themes theme() {
        return configuration.theme();
    }

    public HudConfig hudConfig() {
        return configuration.hud();
    }

    public Network network() {
        return network;
    }

    public ApiClient api() {
        return network.api();
    }

    public UploadQueue uploads() {
        return network.uploads();
    }

    public Players players() {
        return players;
    }

    public PlayerRegistry data() {
        return players.registry();
    }

    public Bypass bypass() {
        return bypass;
    }

    public EntityTracker tracker() {
        return players.tracker();
    }

    public SetupNotifier setup() {
        return players.setup();
    }

    public Storage storage() {
        return storage;
    }

    public DatasetStore datasets() {
        return storage.datasets();
    }

    public me.everyone.oculusai.storage.CrystalDataset crystalData() {
        return crystalData;
    }

    public HistoryStore history() {
        return storage.history();
    }

    public Ui ui() {
        return ui;
    }

    public Hud displays() {
        return ui.hud();
    }

    public Monitor monitors() {
        return ui.monitor();
    }

    public void openErrorLogs(org.bukkit.entity.Player player) {
        new LogsMenu(this, player, errorLogs.snapshot()).open();
    }

    public Menus menus() {
        return ui.menus();
    }

    public Punishments punishments() {
        return punishments;
    }

    public Mitigation mitigation() {
        return mitigation;
    }

    public BanCounter banCounter() {
        return banCounter;
    }

    public Alerts alerts() {
        return alerts;
    }

    public Checks checks() {
        return checks;
    }

    public me.everyone.oculusai.check.engine.PacketCheckPipeline packetChecks() {
        return packetChecks;
    }

    public AimDetection detection() {
        return detection;
    }

    public me.everyone.oculusai.detection.sentinel.SentinelTracker sentinel() {
        return sentinel;
    }

    public me.everyone.oculusai.storage.SentinelDataset sentinelData() {
        return sentinelData;
    }

    public me.everyone.oculusai.storage.ModNotesStore modNotes() {
        return modNotes;
    }

    public me.everyone.oculusai.mod.ModService mod() {
        return mod;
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

    public me.everyone.oculusai.ui.ResourcePack resourcePack() {
        return resourcePack;
    }

    public TestServer testServer() {
        return testServer;
    }

    public Updater updates() {
        return updater;
    }
}
