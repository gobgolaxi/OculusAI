package me.everyone.oculusai.util.player;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;

public final class PlayerListener implements Listener {

    private final OculusAI plugin;

    public PlayerListener(OculusAI plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        plugin.data().add(event.getPlayer());
        plugin.journal().refreshFor(event.getPlayer());
        Player joining = event.getPlayer();
        plugin.tracker().follow(joining);
        plugin.banCounter().seen(joining.getUniqueId());
        plugin.worker().execute(() -> plugin.history().preload(
                joining.getUniqueId(), joining.getName()));

        plugin.replays().follow(joining);

        plugin.displays().resyncAlwaysProb(joining);
        plugin.displays().resyncAlwaysProb();
        plugin.ticks().after(40L, () -> plugin.platform().onEntity(joining, () -> {
            if (!joining.isOnline()) return;
            String brand = joining.getClientBrandName();
            brand = brand == null ? "неизвестный клиент" : brand.replaceAll("[^\\p{L}\\p{N}_.:/+ -]", "");
            brand = brand.substring(0, Math.min(brand.length(), 48));
            var theme = plugin.theme().current();
            plugin.alerts().announceJoin(me.everyone.oculusai.util.core.Msg.parse(
                    "<gradient:" + theme.primary() + ":" + theme.secondary() + ">OculusAI</gradient> <dark_gray>> "
                    + "<gradient:#dddddd:#888888>@" + joining.getName() + "</gradient> <gray>зашёл с версии <white>"
                    + clientVersion(joining) + " <gray>используя <white>" + brand));
        }));
    }

    private String clientVersion(Player player) {
        try {
            Class<?> via = Class.forName("com.viaversion.viaversion.api.Via");
            Object api = via.getMethod("getAPI").invoke(null);
            int protocol = (int) Class.forName("com.viaversion.viaversion.api.ViaAPI")
                    .getMethod("getPlayerVersion", java.util.UUID.class).invoke(api, player.getUniqueId());
            Class<?> versions = Class.forName("com.viaversion.viaversion.api.protocol.version.ProtocolVersion");
            Object version = versions.getMethod("getProtocol", int.class).invoke(null, protocol);
            return versions.getMethod("getName").invoke(version).toString().replaceAll("[^0-9A-Za-z ._/-]", "");
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            int protocol = com.comphenix.protocol.ProtocolLibrary.getProtocolManager().getProtocolVersion(player);
            return "протокол " + protocol;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        plugin.ticks().after(1L, () -> {
            plugin.displays().resyncAlwaysProb(player);
            plugin.displays().resyncAlwaysProb();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        refreshDisplays(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        refreshDisplays(event.getPlayer());
    }

    private void refreshDisplays(Player player) {
        // The client must finish changing world and tracking the target before mounting displays.
        plugin.ticks().after(10L, () -> {
            if (!player.isOnline()) return;
            plugin.displays().resyncAlwaysProb(player);
            plugin.displays().resyncAlwaysProb();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        cleanup(event.getPlayer(), false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onKick(PlayerKickEvent event) {
        cleanup(event.getPlayer(), true);
    }

    private void cleanup(Player player, boolean dropState) {
        PlayerData leaving = plugin.data().get(player);
        if (leaving != null && leaving.recording() && leaving.recordedCount() > 0
                && leaving.recordingLabel() != null) {
            plugin.datasets().commit(leaving, leaving.recordingLabel());
        }

        PlayerData present = plugin.data().get(player);
        if (present != null && present.windowsAnalysed() > 0) {
            plugin.history().note(player.getUniqueId(), player.getName(),
                    dropState ? "kick" : "quit",
                    "buffer " + String.format(Locale.ROOT, "%.1f", present.buffer()));
        }

        plugin.tracker().unfollow(player);
        plugin.tracker().forget(player);
        plugin.replays().unfollow(player);
        plugin.displays().forget(player.getUniqueId());
        plugin.monitors().forget(player.getUniqueId());
        plugin.punishments().forget(player.getUniqueId());
        plugin.checks().forget(player.getUniqueId());
        if (plugin.sentinel() != null) {
            plugin.sentinel().forget(player.getUniqueId());
        }
        plugin.journal().forgetWatcher(player.getUniqueId());
        if (dropState) {
            if (leaving != null) {
                leaving.resetBuffer();
            }
            plugin.replays().forget(player.getUniqueId());
            plugin.data().remove(player.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent event) {
        if (!plugin.journal().isVanished(event.getPlayer().getUniqueId())) {
            return;
        }
        if (event.getNewGameMode() == GameMode.SPECTATOR) {
            return;
        }
        event.setCancelled(true);
        event.getPlayer().sendMessage(plugin.config().prefix()
                + plugin.lang().text("vanish.gamemode-blocked"));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        PlayerData data = plugin.data().get(event.getEntity());
        if (data == null) {
            return;
        }

        data.resetAfterDeath();
        plugin.detection().forget(data.uuid());
        plugin.tracker().forget(event.getEntity());
        plugin.displays().forget(data.uuid());
        plugin.punishments().forget(data.uuid());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onNeuroDamage(org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (!plugin.config().checkAimEnabled()
                || plugin.config().checkAimTestOnly()
                || !plugin.getConfig().getBoolean("checks.aim.cancel-damage", false)) {
            return;
        }
        if (plugin.bypass().isBypassed(attacker) || plugin.api().excluded(attacker)) {
            return;
        }
        PlayerData data = plugin.data().get(attacker);
        if (data == null || data.windowsAnalysed() < 4 || data.warmingAim()) {
            return;
        }
        long ageMs = System.currentTimeMillis() - data.lastProbabilityMs();
        if (data.lastProbabilityMs() == 0L || ageMs > 8_000L) {
            return;
        }
        double threshold = plugin.getConfig().getDouble("checks.aim.cancel-damage-at", 0.75D);
        double prob = data.displayProbability(!plugin.detection().mathEnabled());
        if (prob >= threshold) {
            event.setCancelled(true);
        }
    }
}
