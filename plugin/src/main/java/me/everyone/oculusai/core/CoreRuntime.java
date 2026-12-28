package me.everyone.oculusai.core;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.threading.AsyncWorker;
import me.everyone.oculusai.core.threading.MainThread;
import me.everyone.oculusai.core.threading.TickLoop;

public final class CoreRuntime {

    private final ServiceHost host;
    private final AsyncWorker worker;
    private final MainThread mainThread;
    private final Platform platform;
    private final TickLoop ticks;
    private boolean running;

    public CoreRuntime(OculusAI plugin) {
        this.host = new ServiceHost(plugin.getLogger());
        this.worker = new AsyncWorker(plugin.getLogger());
        this.mainThread = new MainThread(plugin);
        this.platform = new Platform(plugin);
        if (platform.folia()) {
            plugin.getLogger().info("Folia detected: everything runs, per region."
                    + " Holograms, the manikin, the test arena and staff spectating are"
                    + " scheduled per entity and per region instead of reading across"
                    + " boundaries. Three things differ by necessity: a wall-check verdict"
                    + " arrives a tick after the hit instead of cancelling it, replay"
                    + " terrain stops at the suspect's own region, and the test arena has"
                    + " no sidebar because Folia has no scoreboards. The arena also has to"
                    + " be the server's own world - Folia cannot create one while running.");
        }
        this.ticks = register(new TickLoop(plugin));
    }

    public <T extends Service> T register(T service) {
        return host.add(service);
    }

    public void enableAll() {
        host.enableAll();
        running = true;
    }

    public void reloadAll() {
        host.reloadAll();
    }

    public void shutdown() {
        if (running) {
            host.disableAll();
        }
        running = false;
        host.clear();
        worker.shutdown();
    }

    public void abortEnable() {
        host.clear();
        worker.shutdown();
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
}
