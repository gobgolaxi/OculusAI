package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.URLClassLoader;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Service;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;

public final class Updater implements Service {

    private static final Set<String> ALLOWED_HOSTS = Set.of(
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "oculusai.space");

    private static final String RELEASE_PATH = "/gobgolaxi/OculusAI/releases/download/";
    private static final long MAX_BYTES = 30L * 1024L * 1024L;
    private static final long FIRST_CHECK_TICKS = 20L * 15L;
    /** Servers on the test channel look for the next build this often. */
    private static final long TEST_CHECK_PERIOD_MS = 120_000L;

    private final OculusAI plugin;
    private final AtomicReference<String> staged = new AtomicReference<>();
    private final AtomicReference<String> pending = new AtomicReference<>();
    private final AtomicReference<String> notes = new AtomicReference<>("");
    private final AtomicReference<String> rejected = new AtomicReference<>();
    private final AtomicBoolean reloading = new AtomicBoolean(false);
    private HttpClient client;
    private volatile ScheduledFuture<?> task;
    private volatile boolean testChannel;
    private ExecutorService downloads;

    public Updater(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        cleanupOldJars();
        if (!plugin.config().updateEnabled()) {
            return;
        }
        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        downloads = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "OculusAI-update-download");
            thread.setDaemon(true);
            return thread;
        });
        long periodMs = Math.max(60_000L, plugin.config().updateCheckHours() * 3_600_000L);
        testChannel = false;
        task = plugin.worker().repeat(this::check, FIRST_CHECK_TICKS * 50L, periodMs,
                TimeUnit.MILLISECONDS);
    }

    /** Only the service decides which servers get test builds; those then check more often. */
    private synchronized void followTestChannel(JsonObject answer) {
        ScheduledFuture<?> running = task;
        if (testChannel || running == null || running.isCancelled() || !onTestChannel(answer)) {
            return;
        }
        testChannel = true;
        running.cancel(false);
        task = plugin.worker().repeat(this::check, TEST_CHECK_PERIOD_MS, TEST_CHECK_PERIOD_MS,
                TimeUnit.MILLISECONDS);
    }

    /** The test server exists to try these checks, so there they start switched on until somebody decides otherwise. */
    private void startMovementChecks(JsonObject answer) {
        if (!onTestChannel(answer) || !plugin.checks().movementSupported()
                || plugin.getConfig().contains(me.everyone.oculusai.check.Checks.MOVEMENT_PATH, true)) {
            return;
        }
        plugin.platform().onGlobal(() -> {
            if (plugin.getConfig().contains(me.everyone.oculusai.check.Checks.MOVEMENT_PATH, true)) {
                return;
            }
            plugin.getConfig().set(me.everyone.oculusai.check.Checks.MOVEMENT_PATH, true);
            plugin.saveConfig();
            plugin.reloadEverything();
        });
    }

    static boolean onTestChannel(JsonObject answer) {
        return answer != null && answer.has("channel") && answer.get("channel").isJsonPrimitive()
                && "test".equals(answer.get("channel").getAsString());
    }

    @Override
    public void reload() {
        String found = pending.get();
        String waiting = staged.get();
        disable();
        pending.set(found);
        staged.set(waiting);
        enable();
    }

    @Override
    public synchronized void disable() {
        if (task != null) {
            task.cancel(false);
            task = null;
        }
        pending.set(null);
        notes.set("");
        if (downloads != null) {
            downloads.shutdownNow();
            downloads = null;
        }
    }

    public String stagedVersion() {
        return staged.get();
    }

    private void check() {
        String current = plugin.buildVersion();
        String flavour = plugin.buildFlavour();
        if (flavour.isBlank()) {
            return;
        }
        plugin.api().latestBuild(flavour).thenAccept(answer -> consider(answer, current));
    }

    private void consider(JsonObject answer, String current) {
        if (answer == null || !answer.has("version")) {
            return;
        }
        followTestChannel(answer);
        startMovementChecks(answer);
        String newest = answer.get("version").getAsString().trim();
        if (newest.isEmpty() || newest.equals(current) || !newer(newest, current)) {
            return;
        }
        if (newest.equals(staged.get()) || reloading.get()) {
            return;
        }

        notes.set(firstLine(answer.has("notes") ? answer.get("notes").getAsString() : ""));
        pending.set(newest);

        String url = answer.has("url") ? answer.get("url").getAsString() : "";
        String digest = answer.has("sha256") ? answer.get("sha256").getAsString() : "";
        String signature = answer.has("signature") ? answer.get("signature").getAsString() : "";

        if (!plugin.config().updateDownload() || url.isBlank()) {
            return;
        }
        if (!trusted(url)) {
            plugin.getLogger().warning("Refusing update at " + url
                    + ": only https downloads from " + String.join(", ", ALLOWED_HOSTS)
                    + " are accepted.");
            return;
        }
        if (!UpdateSignature.shipped().verify(newest, plugin.buildFlavour(), digest, signature)) {
            if (!newest.equals(rejected.getAndSet(newest))) {
                plugin.getLogger().warning("OculusAI " + newest
                        + " has no valid release signature; it will not be installed automatically.");
            }
            return;
        }
        ExecutorService executor = downloads;
        if (executor == null) {
            return;
        }
        try {
            executor.execute(() -> {
                cleanupOldJars();
                Path stagedJar = download(url, digest);
                if (stagedJar != null) {
                    staged.set(newest);
                    plugin.getLogger().info("OculusAI " + newest + " downloaded; applying live update...");
                    scheduleHotReload(newest, stagedJar);
                }
            });
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
        }
    }

    /**
     * Silently hot-reloads the plugin JAR on the main server thread without a server restart.
     * Falls back cleanly to Bukkit's plugins/update/ folder on Folia or if OS locks prevent swap.
     */
    private void scheduleHotReload(String newest, Path stagedJar) {
        if (plugin.platform().folia()) {
            plugin.getLogger().info("OculusAI " + newest + " staged in plugins/update (Folia requires restart).");
            return;
        }
        Path currentJar = plugin.pluginJar();
        if (currentJar == null || !reloading.compareAndSet(false, true)) {
            return;
        }
        // Capture all JDK/Bukkit references before disabling the old plugin
        final Server server = plugin.getServer();
        final Logger log = server.getLogger();
        final PluginManager pm = server.getPluginManager();
        final Plugin oldPlugin = plugin;
        final String pluginName = oldPlugin.getName();
        final ClassLoader oldLoader = oldPlugin.getClass().getClassLoader();
        final Path pluginsDir = resolvePluginsDir(server, currentJar);

        plugin.mainThread().run(() -> {
            boolean disabled = false;
            try {
                // 1. Capture & unregister commands bound to the old plugin instance
                java.util.List<PluginCommand> oldCommands = unregisterCommands(server, pm, oldPlugin);

                // 2. Disable the old plugin (unregisters all Bukkit & ProtocolLib listeners, tasks, threads)
                pm.disablePlugin(oldPlugin);
                disabled = true;

                // 3. Remove old plugin from SimplePluginManager, PaperPluginInstanceManager, LaunchEntryPointHandler & ClassLoaderStorage
                removeFromPluginManagers(pm, oldPlugin, pluginName, oldLoader);

                // 4. Write new JAR to a clean versioned file in plugins/ BEFORE closing oldLoader
                //    so if loadPlugin ever fails, oldPlugin can still be safely re-enabled!
                Path targetPath = pluginsDir.resolve("OculusAI-" + newest + ".jar");
                if (targetPath.toAbsolutePath().normalize().equals(currentJar.toAbsolutePath().normalize())) {
                    targetPath = pluginsDir.resolve("OculusAI-" + newest + "-live.jar");
                }
                Files.copy(stagedJar, targetPath, StandardCopyOption.REPLACE_EXISTING);

                // 5. Load & enable the new plugin JAR live
                Plugin fresh = pm.loadPlugin(targetPath.toFile());
                if (fresh == null) {
                    throw new IllegalStateException("PluginManager.loadPlugin returned null for " + targetPath.getFileName());
                }
                fresh.onLoad();
                pm.enablePlugin(fresh);
                if (!fresh.isEnabled()) {
                    throw new IllegalStateException("Updated plugin did not enable; keeping the old JAR");
                }

                // 5b. Rebind any cached Brigadier PluginCommand wrappers to the new live plugin instance
                rebindOldCommands(oldCommands, fresh);

                // 6. Sync command tree for server and all online players
                try {
                    server.getClass().getMethod("syncCommands").invoke(server);
                } catch (Throwable ignored) {
                }
                for (org.bukkit.entity.Player p : server.getOnlinePlayers()) {
                    try {
                        p.updateCommands();
                    } catch (Throwable ignored) {
                    }
                }

                // 7. ONLY AFTER new plugin is enabled: close old classloader and remove old JAR
                if (oldLoader instanceof URLClassLoader ucl) {
                    try {
                        ucl.close();
                    } catch (IOException ignored) {
                    }
                }
                cleanupOldJars(targetPath, pluginsDir, newest, log);
                try {
                    Files.deleteIfExists(stagedJar);
                } catch (IOException failure) {
                    log.warning("[OculusAI] Could not clear staged update: " + failure.getMessage());
                }

                log.info("[OculusAI] Auto-updated and hot-reloaded to v" + newest + " live without restart.");
            } catch (Throwable error) {
                log.warning("[OculusAI] Live hot-reload to v" + newest + " fell back to restart staging: "
                        + error.getClass().getSimpleName() + ": " + error.getMessage());
                if (disabled && !oldPlugin.isEnabled()) {
                    try {
                        pm.enablePlugin(oldPlugin);
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    private void cleanupOldJars() {
        Path current = plugin.pluginJar();
        if (current == null || !plugin.isEnabled()) return;
        cleanupOldJars(current, resolvePluginsDir(plugin.getServer(), current),
                plugin.buildVersion(), plugin.getLogger());
    }

    private static void cleanupOldJars(Path current, Path directory, String version, Logger log) {
        if (directory == null) return;
        try (var files = Files.list(directory)) {
            for (Path candidate : files.filter(p -> p.getFileName().toString().endsWith(".jar")).toList()) {
                if (Files.isSymbolicLink(candidate) || Files.isSameFile(current, candidate)) continue;
                var descriptor = readPluginDescriptor(candidate);
                if (descriptor == null || !obsoleteJar(descriptor.getString("name"),
                        descriptor.getString("main"), descriptor.getString("version"), version)) continue;
                try {
                    Files.delete(candidate);
                    log.info("Removed obsolete plugin JAR: " + candidate.getFileName());
                } catch (IOException locked) {
                    log.warning("Could not remove obsolete JAR " + candidate.getFileName()
                            + "; remove it after stopping the server: " + locked.getMessage());
                }
            }
        } catch (IOException failure) {
            log.warning("Could not scan old plugin JARs: " + failure.getMessage());
        }
    }

    private static org.bukkit.configuration.file.YamlConfiguration readPluginDescriptor(Path jar) {
        try (var zip = new java.util.zip.ZipFile(jar.toFile())) {
            var entry = zip.getEntry("plugin.yml");
            if (entry == null) return null;
            var config = new org.bukkit.configuration.file.YamlConfiguration();
            try (var reader = new java.io.InputStreamReader(zip.getInputStream(entry),
                    java.nio.charset.StandardCharsets.UTF_8)) {
                config.load(reader);
            }
            return config;
        } catch (Exception unreadable) {
            return null;
        }
    }

    private Path findInstalledJar(Path loadedJar) throws IOException {
        Path directory = resolvePluginsDir(plugin.getServer(), loadedJar);
        if (directory == null) return null;
        Path sameName = directory.resolve(loadedJar.getFileName());
        if (matchesInstalledVersion(sameName)) return sameName;

        Path match = null;
        try (var files = Files.list(directory)) {
            for (Path candidate : files.filter(p -> p.getFileName().toString().endsWith(".jar")).toList()) {
                if (!matchesInstalledVersion(candidate)) continue;
                if (match != null) return null;
                match = candidate;
            }
        }
        return match;
    }

    private boolean matchesInstalledVersion(Path candidate) {
        if (!Files.isRegularFile(candidate) || Files.isSymbolicLink(candidate)) return false;
        var descriptor = readPluginDescriptor(candidate);
        return descriptor != null && plugin.getName().equals(descriptor.getString("name"))
                && plugin.getDescription().getMain().equals(descriptor.getString("main"))
                && plugin.getDescription().getVersion().equals(descriptor.getString("version"));
    }

    static boolean obsoleteJar(String name, String main, String version, String current) {
        return "OculusAI".equals(name) && "me.everyone.oculusai.OculusAI".equals(main)
                && version != null && current != null && newer(current, version);
    }

    private static Path resolvePluginsDir(Server server, Path currentJar) {
        File updateFolder = server.getUpdateFolderFile();
        if (updateFolder != null && updateFolder.getParentFile() != null) {
            return updateFolder.getParentFile().toPath();
        }
        return currentJar.getParent();
    }

    @SuppressWarnings("unchecked")
    private static java.util.List<PluginCommand> unregisterCommands(Server server, PluginManager pm, Plugin target) {
        java.util.List<PluginCommand> captured = new java.util.ArrayList<>();
        try {
            Object cmap = null;
            try {
                cmap = server.getClass().getMethod("getCommandMap").invoke(server);
            } catch (Throwable ignored) {
            }
            if (cmap == null) {
                Object manager = unwrapPluginManager(pm);
                Field cmapField = findField(manager.getClass(), "commandMap");
                if (cmapField != null) {
                    cmapField.setAccessible(true);
                    cmap = cmapField.get(manager);
                }
            }
            if (!(cmap instanceof SimpleCommandMap simpleMap)) {
                return captured;
            }
            Field knownField = findField(cmap.getClass(), "knownCommands");
            if (knownField == null) {
                return captured;
            }
            knownField.setAccessible(true);
            Map<String, Command> known = (Map<String, Command>) knownField.get(cmap);
            if (known == null) {
                return captured;
            }
            String prefix = target.getName().toLowerCase(Locale.ROOT) + ":";
            java.util.Set<String> removedLabels = new java.util.HashSet<>();
            for (Map.Entry<String, Command> entry : new java.util.ArrayList<>(known.entrySet())) {
                Command cmd = entry.getValue();
                boolean owned = (cmd instanceof PluginCommand pcmd && pcmd.getPlugin() == target)
                        || entry.getKey().toLowerCase(Locale.ROOT).startsWith(prefix);
                if (owned) {
                    if (cmd instanceof PluginCommand pcmd && !captured.contains(pcmd)) {
                        captured.add(pcmd);
                    }
                    removedLabels.add(entry.getKey().toLowerCase(Locale.ROOT));
                    cmd.unregister(simpleMap);
                    known.remove(entry.getKey());
                }
            }
            if (!removedLabels.isEmpty()) {
                purgeBrigadierNodes(server, removedLabels);
            }
        } catch (Exception error) {
            server.getLogger().log(java.util.logging.Level.WARNING,
                    "[OculusAI] Could not unregister commands before live update", error);
        }
        return captured;
    }

    private static void rebindOldCommands(java.util.List<PluginCommand> oldCommands, Plugin fresh) {
        if (oldCommands == null || oldCommands.isEmpty() || !(fresh instanceof org.bukkit.plugin.java.JavaPlugin jp)) {
            return;
        }
        try {
            Field ownerField = findField(PluginCommand.class, "owningPlugin");
            if (ownerField != null) {
                ownerField.setAccessible(true);
            }
            for (PluginCommand oldCmd : oldCommands) {
                PluginCommand freshCmd = jp.getCommand(oldCmd.getName());
                if (ownerField != null) {
                    ownerField.set(oldCmd, fresh);
                }
                if (freshCmd != null) {
                    oldCmd.setExecutor(freshCmd.getExecutor());
                    oldCmd.setTabCompleter(freshCmd.getTabCompleter());
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void purgeBrigadierNodes(Server server, java.util.Set<String> labels) {
        // 1. NMS MinecraftServer.getCommands().getDispatcher().getRoot() (the live runtime dispatcher!)
        try {
            Object mcServer = server.getClass().getMethod("getServer").invoke(server);
            if (mcServer != null) {
                Object nmsCommands = mcServer.getClass().getMethod("getCommands").invoke(mcServer);
                if (nmsCommands != null) {
                    Object dispatcher = nmsCommands.getClass().getMethod("getDispatcher").invoke(nmsCommands);
                    purgeDispatcherRoot(dispatcher, labels);
                }
            }
        } catch (Throwable ignored) {
        }
        // 2. PaperCommands.INSTANCE.getDispatcherInternal().getRoot()
        try {
            Class<?> paperCmdsCls = Class.forName("io.papermc.paper.command.brigadier.PaperCommands");
            Object instance = paperCmdsCls.getField("INSTANCE").get(null);
            if (instance != null) {
                Object dispatcher = paperCmdsCls.getMethod("getDispatcherInternal").invoke(instance);
                purgeDispatcherRoot(dispatcher, labels);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void purgeDispatcherRoot(Object dispatcher, java.util.Set<String> labels) {
        if (dispatcher == null) {
            return;
        }
        try {
            Object root = dispatcher.getClass().getMethod("getRoot").invoke(dispatcher);
            if (root == null) {
                return;
            }
            for (String fieldName : new String[]{"children", "literals", "arguments"}) {
                Field f = findField(root.getClass(), fieldName);
                if (f != null) {
                    f.setAccessible(true);
                    Object mapObj = f.get(root);
                    if (mapObj instanceof Map<?, ?> map) {
                        for (String label : labels) {
                            map.remove(label);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @SuppressWarnings("unchecked")
    private static void removeFromPluginManagers(PluginManager pm, Plugin target, String name, ClassLoader oldLoader) {
        // 1. Clean Bukkit SimplePluginManager directly
        cleanManagerFields(pm, target, name);

        // 2. Clean Paper 1.20.5+ / 1.21+ PaperPluginManagerImpl & PaperPluginInstanceManager
        try {
            Class<?> paperPmCls = Class.forName("io.papermc.paper.plugin.manager.PaperPluginManagerImpl");
            Object paperPm = paperPmCls.getMethod("getInstance").invoke(null);
            if (paperPm != null) {
                Field instField = findField(paperPm.getClass(), "instanceManager");
                if (instField != null) {
                    instField.setAccessible(true);
                    Object inst = instField.get(paperPm);
                    if (inst != null) {
                        cleanManagerFields(inst, target, name);
                        // Remove plugin node from Paper's dependencyTree graph
                        try {
                            Object graph = inst.getClass().getMethod("getDependencyGraph").invoke(inst);
                            if (graph != null) {
                                graph.getClass().getMethod("removeNode", Object.class).invoke(graph, name);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        // 3. Clean Paper LaunchEntryPointHandler provider storage (prevents "duplicate plugin identifier")
        try {
            Class<?> handlerCls = Class.forName("io.papermc.paper.plugin.entrypoint.LaunchEntryPointHandler");
            Object handler = handlerCls.getField("INSTANCE").get(null);
            if (handler != null) {
                Object storageMap = handlerCls.getMethod("getStorage").invoke(handler);
                if (storageMap instanceof Map<?, ?> map) {
                    for (Object storage : map.values()) {
                        if (storage == null) {
                            continue;
                        }
                        try {
                            Object providers = storage.getClass().getMethod("getRegisteredProviders").invoke(storage);
                            if (providers instanceof java.util.Collection<?> col) {
                                Iterator<?> it = col.iterator();
                                while (it.hasNext()) {
                                    Object provider = it.next();
                                    try {
                                        Object meta = provider.getClass().getMethod("getMeta").invoke(provider);
                                        if (meta != null) {
                                            String pName = String.valueOf(meta.getClass().getMethod("getName").invoke(meta));
                                            if (name.equalsIgnoreCase(pName)) {
                                                it.remove();
                                            }
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        // 4. Unregister old ConfiguredPluginClassLoader from PaperClassLoaderStorage
        try {
            Class<?> clStorageCls = Class.forName("io.papermc.paper.plugin.provider.classloader.PaperClassLoaderStorage");
            Object clStorage = clStorageCls.getMethod("instance").invoke(null);
            if (clStorage != null) {
                for (java.lang.reflect.Method m : clStorage.getClass().getMethods()) {
                    if (m.getName().equals("unregisterClassloader") && m.getParameterCount() == 1) {
                        m.invoke(clStorage, oldLoader);
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void cleanManagerFields(Object manager, Plugin target, String name) {
        try {
            Field pluginsField = findField(manager.getClass(), "plugins");
            if (pluginsField != null) {
                pluginsField.setAccessible(true);
                Object list = pluginsField.get(manager);
                if (list instanceof List<?> plugins) {
                    plugins.remove(target);
                }
            }
            Field lookupField = findField(manager.getClass(), "lookupNames");
            if (lookupField != null) {
                lookupField.setAccessible(true);
                Object map = lookupField.get(manager);
                if (map instanceof Map<?, ?> lookup) {
                    lookup.remove(name);
                    lookup.remove(name.toLowerCase(Locale.ROOT));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Object unwrapPluginManager(PluginManager pm) {
        // Paper 1.20.5+ wraps SimplePluginManager inside PaperPluginManagerImpl.instanceManager
        Field instanceMgr = findField(pm.getClass(), "instanceManager");
        if (instanceMgr != null) {
            try {
                instanceMgr.setAccessible(true);
                Object inner = instanceMgr.get(pm);
                if (inner != null) {
                    return inner;
                }
            } catch (Throwable ignored) {
            }
        }
        return pm;
    }

    private static Field findField(Class<?> type, String name) {
        Class<?> cur = type;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    static boolean trusted(String url) {
        if (!url.startsWith("https://")) {
            return false;
        }
        try {
            URI uri = URI.create(url).normalize();
            String host = uri.getHost();
            if (host == null || !ALLOWED_HOSTS.contains(host.toLowerCase(Locale.ROOT))) {
                return false;
            }
            return !"github.com".equalsIgnoreCase(host)
                    || (uri.getPath() != null && uri.getPath().startsWith(RELEASE_PATH));
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static boolean newer(String candidate, String current) {
        int[] left = parse(candidate);
        int[] right = parse(current);
        if (left == null || right == null) {
            return false;
        }
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int a = i < left.length ? left[i] : 0;
            int b = i < right.length ? right[i] : 0;
            if (a != b) {
                return a > b;
            }
        }
        return false;
    }

    private static int[] parse(String version) {
        String core = version.split("-", 2)[0].trim();
        if (core.isEmpty()) {
            return null;
        }
        String[] parts = core.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException notANumber) {
                return null;
            }
        }
        return out;
    }

    private Path download(String url, String expected) {
        Path jar = plugin.pluginJar();
        if (jar == null) {
            return null;
        }
        Path folder = plugin.getServer().getUpdateFolderFile().toPath();
        Path temporary = null;
        try {
            Files.createDirectories(folder);
            temporary = Files.createTempFile(folder, "oculusai-", ".part");

            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMinutes(2))
                    .GET()
                    .build();
            HttpResponse<InputStream> response =
                    client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() / 100 != 2) {
                try (InputStream ignored = response.body()) {
                    // Close response stream on non-2xx status.
                } catch (IOException ignored) {
                }
                plugin.getLogger().warning("Update download answered "
                        + response.statusCode() + "; keeping the current build.");
                return null;
            }
            if (response.uri() == null || !trusted(response.uri().toString())) {
                try (InputStream ignored = response.body()) {
                    // Close response stream on untrusted redirect.
                } catch (IOException ignored) {
                }
                plugin.getLogger().warning("Update download redirected to an untrusted "
                        + "location; refusing the file.");
                return null;
            }

            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long total = 0L;
            try (InputStream in = response.body();
                 OutputStream out = Files.newOutputStream(temporary)) {
                byte[] chunk = new byte[16 * 1024];
                int read;
                while ((read = in.read(chunk)) > 0) {
                    total += read;
                    if (total > MAX_BYTES) {
                        plugin.getLogger().warning(
                                "Update download is over " + (MAX_BYTES / 1024 / 1024)
                                + " MB; refusing it.");
                        return null;
                    }
                    sha.update(chunk, 0, read);
                    out.write(chunk, 0, read);
                }
            }

            String actual = hex(sha.digest());
            if (expected == null || !actual.equalsIgnoreCase(expected)) {
                plugin.getLogger().warning("Update digest does not match what the service named"
                        + " (expected " + expected + ", got " + actual + "); discarding it.");
                return null;
            }

            Path installJar = findInstalledJar(jar);
            if (installJar == null) {
                plugin.getLogger().warning("Could not uniquely identify the installed OculusAI JAR in the plugins folder for restart staging.");
                return null;
            }
            Path destination = folder.resolve(installJar.getFileName());
            Files.move(temporary, destination, StandardCopyOption.REPLACE_EXISTING);
            temporary = null;
            return destination;
        } catch (IOException | InterruptedException | NoSuchAlgorithmException error) {
            plugin.getLogger().warning("Could not stage the update: " + error.getMessage());
            if (error instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return null;
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            builder.append(Character.forDigit((value >> 4) & 0xF, 16));
            builder.append(Character.forDigit(value & 0xF, 16));
        }
        return builder.toString();
    }

    static String firstLine(String value) {
        if (value == null) {
            return "";
        }
        String line = value.strip();
        int newline = line.indexOf('\n');
        if (newline >= 0) {
            line = line.substring(0, newline).strip();
        }
        return line.length() > 120 ? line.substring(0, 117) + "..." : line;
    }

    public String pendingVersion() {
        return pending.get();
    }

    public void checkNow(CommandSender sender) {
        String flavour = plugin.buildFlavour();
        if (flavour.isBlank()) {
            sender.sendMessage(plugin.config().prefix()
                    + plugin.lang().text("update.unknown-build"));
            return;
        }
        sender.sendMessage(plugin.config().prefix() + plugin.lang().text("update.checking"));
        String current = plugin.buildVersion();
        plugin.api().latestBuild(flavour).thenAccept(answer -> {
            consider(answer, current);
            plugin.mainThread().run(() -> {
                String found = pending.get();
                if (found == null) {
                    sender.sendMessage(plugin.config().prefix()
                            + plugin.lang().text("update.current",
                                    Map.of("version", current)));
                } else {
                    sender.sendMessage(plugin.config().prefix()
                            + "Updating OculusAI to v" + found + " automatically...");
                }
            });
        });
    }

    public List<String> describe() {
        String waiting = staged.get();
        return List.of(
                "version " + plugin.buildVersion() + " (" + plugin.buildFlavour() + ")",
                "checks " + (plugin.config().updateEnabled()
                        ? "every " + plugin.config().updateCheckHours() + "h (silent hot-reload)" : "off"),
                "downloads " + (plugin.config().updateDownload() ? "on" : "off"),
                pending.get() == null ? "up to date" : pending.get() + " available",
                waiting == null ? "nothing staged" : waiting + " staged");
    }
}
