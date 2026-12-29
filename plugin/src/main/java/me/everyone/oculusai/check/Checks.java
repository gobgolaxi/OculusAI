package me.everyone.oculusai.check;

import me.everyone.oculusai.check.ml.AimCheck;
import me.everyone.oculusai.check.ml.CombatCheck;
import me.everyone.oculusai.check.ml.CrystalCheck;
import me.everyone.oculusai.check.ml.PlayerCheck;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

public final class Checks implements Service {

    /** Switch of every movement, combat and packet check. A config without the key keeps them off. */
    public static final String MOVEMENT_PATH = "checks.movement-flags";

    private final OculusAI plugin;
    private final List<CombatCheck> combatChecks = new ArrayList<>();
    private final List<PlayerCheck> playerChecks = new ArrayList<>();
    private CrystalCheck crystalCheck;
    private List<Check> movementChecks = List.of();
    private Function<Player, String> movementStatus;

    public Checks(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        reload();
    }

    @Override
    public void disable() {
        combatChecks.clear();
        playerChecks.clear();
        crystalCheck = null;
    }

    @Override
    public void reload() {
        combatChecks.clear();
        playerChecks.clear();
        playerChecks.add(new AimCheck(plugin));
        crystalCheck = new CrystalCheck(plugin);
    }

    public List<Check> all() {
        List<Check> result = new ArrayList<>(combatChecks);
        result.addAll(playerChecks);
        if (crystalCheck != null) {
            result.add(crystalCheck);
        }
        result.addAll(movementChecks);
        return List.copyOf(result);
    }

    /** Adds the checks of a module that raises its own alerts. */
    public void movement(List<Check> checks, Function<Player, String> status) {
        movementChecks = List.copyOf(checks);
        movementStatus = status;
    }

    /** Whether this server version has those checks at all. */
    public boolean movementSupported() {
        return movementStatus != null;
    }

    /** Whether this player's movement is being checked, or null where the server version has no such check. */
    public String movementStatus(Player player) {
        return movementStatus == null ? null : movementStatus.apply(player);
    }

    public Check find(String id) {
        for (Check check : all()) {
            if (check.id().equalsIgnoreCase(id)) {
                return check;
            }
        }
        return null;
    }

    public boolean onAttack(Player attacker, PlayerData data, int targetEntityId) {
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(attacker)) {
            return false;
        }

        for (CombatCheck check : combatChecks) {
            if (check.readsBlocks() && plugin.platform().folia()) {
                plugin.platform().onEntity(attacker,
                        () -> judge(check, attacker, data, targetEntityId));
                continue;
            }
            CheckResult result = test(check, attacker, data, targetEntityId);
            if (result == null || !result.failed()) {
                if (result != null) {
                    plugin.alerts().reset(data.uuid(), check.id());
                }
                continue;
            }

            boolean test = check.testOnly() && plugin.config().checkTestMode();
            if (plugin.alerts().raise(data, check, result, test) == Alerts.Outcome.NONE) {
                continue;
            }
            return !test && result.cancel();
        }
        return false;
    }

    private void judge(CombatCheck check, Player attacker, PlayerData data, int targetEntityId) {
        if (!attacker.isOnline()) {
            return;
        }
        CheckResult result = test(check, attacker, data, targetEntityId);
        if (result == null || !result.failed()) {
            if (result != null) {
                plugin.alerts().reset(data.uuid(), check.id());
            }
            return;
        }
        plugin.alerts().raise(data, check, result,
                check.testOnly() && plugin.config().checkTestMode());
    }

    public boolean onPrediction(PlayerData data) {
        Player player = data.player();
        if (!plugin.config().analysisEnabled() || !player.isOnline()
                || plugin.bypass().isBypassed(player)) {
            return false;
        }

        boolean alerted = false;
        for (PlayerCheck check : playerChecks) {
            CheckResult result = test(check, data);
            if (result == null || !result.failed()) {
                if (result != null) {
                    plugin.alerts().reset(data.uuid(), check.id());
                }
                continue;
            }

            boolean test = check.testOnly() && plugin.config().checkTestMode();
            if (plugin.alerts().raise(data, check, result, test) == Alerts.Outcome.SENT) {
                alerted |= !test;
            }
        }
        return alerted;
    }

    public boolean onCrystalPrediction(PlayerData data) {
        Player player = data.player();
        if (crystalCheck == null || !plugin.config().analysisEnabled() || !player.isOnline()
                || plugin.bypass().isBypassed(player)) {
            return false;
        }
        CheckResult result = test(crystalCheck, data);
        if (result == null || !result.failed()) {
            if (result != null) {
                plugin.alerts().reset(data.uuid(), crystalCheck.id());
            }
            return false;
        }
        boolean test = crystalCheck.testOnly() && plugin.config().checkTestMode();
        return plugin.alerts().raise(data, crystalCheck, result, test) == Alerts.Outcome.SENT && !test;
    }



    private CheckResult test(CombatCheck check, Player attacker, PlayerData data, int targetEntityId) {
        try {
            return check.test(attacker, data, targetEntityId);
        } catch (Throwable failure) {
            plugin.getLogger().log(Level.SEVERE,
                    "Check " + check.id() + " failed while reading an attack", failure);
            plugin.alerts().reset(data.uuid(), check.id());
            return null;
        }
    }

    private CheckResult test(PlayerCheck check, PlayerData data) {
        try {
            return check.test(data);
        } catch (Throwable failure) {
            plugin.getLogger().log(Level.SEVERE,
                    "Check " + check.id() + " failed while reading a prediction", failure);
            plugin.alerts().reset(data.uuid(), check.id());
            return null;
        }
    }

    public void forget(UUID uuid) {
        plugin.alerts().forget(uuid);
    }
}
