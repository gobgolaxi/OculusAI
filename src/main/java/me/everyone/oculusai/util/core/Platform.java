package me.everyone.oculusai.util.core;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;
import me.everyone.oculusai.OculusAI;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

public final class Platform {

    public interface Cancellable {
        void cancel();
    }

    private final OculusAI plugin;
    private final boolean folia;

    public Platform(OculusAI plugin) {
        this.plugin = plugin;
        this.folia = detect();
    }

    public boolean folia() {
        return folia;
    }

    private static boolean detect() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer", false,
                    Bukkit.getServer().getClass().getClassLoader());
            return true;
        } catch (Throwable absent) {
            return false;
        }
    }

    public Cancellable globalRepeating(long initialDelayTicks, long periodTicks, Runnable action) {
        long delay = Math.max(1L, initialDelayTicks);
        long period = Math.max(1L, periodTicks);
        if (!folia) {
            var task = plugin.getServer().getScheduler()
                    .runTaskTimer(plugin, action, delay, period);
            return task::cancel;
        }
        Object scheduler = invoke(Bukkit.class, "getGlobalRegionScheduler", null);
        Object task = invoke(scheduler, "runAtFixedRate",
                new Class<?>[] {org.bukkit.plugin.Plugin.class, Consumer.class, long.class, long.class},
                plugin, (Consumer<Object>) ignored -> action.run(), delay, period);
        return () -> invoke(task, "cancel", null);
    }

    public void onGlobal(Runnable action) {
        if (action == null) {
            return;
        }
        if (!folia) {
            plugin.mainThread().run(action);
            return;
        }
        Object scheduler = invoke(Bukkit.class, "getGlobalRegionScheduler", null);
        invoke(scheduler, "run",
                new Class<?>[] {org.bukkit.plugin.Plugin.class, Consumer.class},
                plugin, (Consumer<Object>) ignored -> action.run());
    }

    public void onEntity(Entity entity, Runnable action) {
        if (entity == null) {
            return;
        }
        if (!folia) {
            plugin.mainThread().run(action);
            return;
        }
        Object scheduler = invoke(entity, "getScheduler", null);
        invoke(scheduler, "run",
                new Class<?>[] {org.bukkit.plugin.Plugin.class, Consumer.class, Runnable.class},
                plugin, (Consumer<Object>) ignored -> action.run(), null);
    }

    public Cancellable entityRepeating(Entity entity, long initialDelayTicks, long periodTicks,
                                       Runnable action) {
        long delay = Math.max(1L, initialDelayTicks);
        long period = Math.max(1L, periodTicks);
        if (!folia) {
            var task = plugin.getServer().getScheduler()
                    .runTaskTimer(plugin, action, delay, period);
            return task::cancel;
        }
        Object scheduler = invoke(entity, "getScheduler", null);
        Object task = invoke(scheduler, "runAtFixedRate",
                new Class<?>[] {org.bukkit.plugin.Plugin.class, Consumer.class, Runnable.class,
                        long.class, long.class},
                plugin, (Consumer<Object>) ignored -> action.run(), null, delay, period);
        return () -> {
            if (task != null) {
                invoke(task, "cancel", null);
            }
        };
    }

    public void onRegion(Location where, Runnable action) {
        if (where == null || where.getWorld() == null) {
            return;
        }
        if (!folia) {
            plugin.mainThread().run(action);
            return;
        }
        Object scheduler = invoke(Bukkit.class, "getRegionScheduler", null);
        invoke(scheduler, "execute",
                new Class<?>[] {org.bukkit.plugin.Plugin.class, org.bukkit.World.class,
                        int.class, int.class, Runnable.class},
                plugin, where.getWorld(), where.getBlockX() >> 4, where.getBlockZ() >> 4,
                action);
    }

    public Cancellable regionRepeating(Location where, long initialDelayTicks,
                                       long periodTicks, Runnable action) {
        long delay = Math.max(1L, initialDelayTicks);
        long period = Math.max(1L, periodTicks);
        if (where == null || where.getWorld() == null) {
            return () -> { };
        }
        if (!folia) {
            var task = plugin.getServer().getScheduler()
                    .runTaskTimer(plugin, action, delay, period);
            return task::cancel;
        }
        Object scheduler = invoke(Bukkit.class, "getRegionScheduler", null);
        Object task = invoke(scheduler, "runAtFixedRate",
                new Class<?>[] {org.bukkit.plugin.Plugin.class, Location.class, Consumer.class,
                        long.class, long.class},
                plugin, where, (Consumer<Object>) ignored -> action.run(), delay, period);
        return () -> {
            if (task != null) {
                invoke(task, "cancel", null);
            }
        };
    }

    public boolean owns(Entity entity) {
        if (entity == null) {
            return false;
        }
        if (!folia) {
            return plugin.mainThread().isCurrent();
        }
        Object answer = invoke(Bukkit.getServer(), "isOwnedByCurrentRegion",
                new Class<?>[] {Entity.class}, entity);
        return answer instanceof Boolean owned && owned;
    }

    public boolean owns(org.bukkit.World world, int chunkX, int chunkZ) {
        if (world == null) {
            return false;
        }
        if (!folia) {
            return plugin.mainThread().isCurrent();
        }
        Object answer = invoke(Bukkit.getServer(), "isOwnedByCurrentRegion",
                new Class<?>[] {org.bukkit.World.class, int.class, int.class},
                world, chunkX, chunkZ);
        return answer instanceof Boolean owned && owned;
    }

    public void teleport(Player player, Location destination, Runnable arrived) {
        if (player == null || destination == null) {
            return;
        }
        player.teleportAsync(destination).thenAccept(moved -> {
            if (moved && arrived != null) {
                onEntity(player, arrived);
            }
        });
    }

    private static Method lookup(Class<?> owner, String name, Class<?>[] signature)
            throws NoSuchMethodException {
        Method direct = signature == null ? owner.getMethod(name) : owner.getMethod(name, signature);
        if (Modifier.isPublic(direct.getDeclaringClass().getModifiers())) {
            return direct;
        }
        for (Class<?> type : supertypes(owner)) {
            if (!Modifier.isPublic(type.getModifiers())) {
                continue;
            }
            try {
                return signature == null ? type.getMethod(name) : type.getMethod(name, signature);
            } catch (NoSuchMethodException notHere) {
            }
        }
        direct.setAccessible(true);
        return direct;
    }

    private static java.util.Set<Class<?>> supertypes(Class<?> type) {
        java.util.Set<Class<?>> found = new java.util.LinkedHashSet<>();
        java.util.Deque<Class<?>> queue = new java.util.ArrayDeque<>();
        queue.add(type);
        while (!queue.isEmpty()) {
            Class<?> next = queue.poll();
            for (Class<?> parent : next.getInterfaces()) {
                if (found.add(parent)) {
                    queue.add(parent);
                }
            }
            Class<?> superclass = next.getSuperclass();
            if (superclass != null && superclass != Object.class && found.add(superclass)) {
                queue.add(superclass);
            }
        }
        return found;
    }

    private static Object invoke(Object target, String name, Class<?>[] signature, Object... args) {
        boolean isStatic = target instanceof Class<?>;
        Class<?> owner = isStatic ? (Class<?>) target : target.getClass();
        try {
            Method method = lookup(owner, name, signature);
            return method.invoke(isStatic ? null : target, args);
        } catch (NoSuchMethodException | IllegalAccessException | SecurityException failure) {
            throw new IllegalStateException(
                    "This server's " + name + " does not look like Folia's", failure);
        } catch (InvocationTargetException failure) {
            Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Folia's " + name + " failed", cause);
        }
    }
}
