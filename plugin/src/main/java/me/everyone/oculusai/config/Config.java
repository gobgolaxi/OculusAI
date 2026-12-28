package me.everyone.oculusai.config;

import me.everyone.oculusai.core.Service;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.punishment.Animations;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

public final class Config implements Service {

    public static final String DEFAULT_KICK_MESSAGE = "[oculusai.space] You are suspected of using cheats. "
            + "If you believe this is a mistake, please contact a server administrator.";
    private static final int DEFAULT_AIM_SMOOTH_WINDOWS = 2;
    private static final double DEFAULT_BUFFER_GAIN = 8.0D;
    private static final double DEFAULT_BUFFER_DECAY = 3.0D;
    private static final double DEFAULT_SUSPICION = 0.8D;
    private static final double DEFAULT_BUFFER_MAX_STEP = 1.5D;
    private static final double DEFAULT_BUFFER_MAX = 20.0D;
    private static final double DEFAULT_ALERT_AT = 11.0D;
    private static final double DEFAULT_PUNISH_AT = 15.0D;
    private static final long DEFAULT_AIM_ALERT_COOLDOWN_MS = 2_000L;

    private final OculusAI plugin;

    private String prefix = "";
    private String language = "ru";
    private String apiUrl = "https://oculusai.space";
    private String arenaUrl = apiUrl;
    private int apiTimeoutMs = 5000;
    private String apiKey = "";
    private String site = "https://oculusai.space";
    private String datasetKey = "";

    private int windowTicks = 20;
    private int minAttacks = 1;
    private int combatTicks = 40;
    private double minRotation = 5.0D;
    private double minAttackRotation = 2.5D;
    private int runningHorizon = 15;
    private int smoothWindows = DEFAULT_AIM_SMOOTH_WINDOWS;
    private boolean updateEnabled = true;
    private boolean updateDownload = true;
    private int updateCheckHours = 6;
    private int updateRemindSeconds = 15;

    private String bufferMode = me.everyone.oculusai.detection.stats.SuspicionBuffer.DEFAULT_MODE;
    private double suspicion = DEFAULT_SUSPICION;
    private double gain = DEFAULT_BUFFER_GAIN;
    private double decay = DEFAULT_BUFFER_DECAY;
    private double bufferLeak = 0.4D;
    private double bufferMax = DEFAULT_BUFFER_MAX;
    private double bufferMaxStep = DEFAULT_BUFFER_MAX_STEP;
    private double alertAt = DEFAULT_ALERT_AT;
    private double punishAt = DEFAULT_PUNISH_AT;
    private long alertCooldownMs = DEFAULT_AIM_ALERT_COOLDOWN_MS;
    private String alertSound = "BLOCK_NOTE_BLOCK_BELL";
    private float alertSoundVolume = 1.0F;
    private float alertSoundPitch = 1.2F;
    private String alertSymbol = "⚠";

    private boolean punishmentEnabled = false;
    private String punishmentCommand = "";
    private String punishmentBroadcast = "";
    private long punishmentCooldownMs = 60_000L;
    private boolean punishmentSkipWhileRecording = true;
    private boolean punishmentStrip = false;
    private int punishmentBanAfter = 0;
    private String punishmentBanCommand = "";
    private String punishmentKickMessage = DEFAULT_KICK_MESSAGE;
    private String punishmentAnimation = Animations.RANDOM;

    private int progressSeconds = 15;
    private int monitorPvpSeconds = 5;
    private boolean monitorEnabled = false;
    private String actionBarFormat = "";
    private int hologramLines = 6;
    private int hologramSeconds = 30;
    private double hologramOffset = 1.1D;

    private int historyKeep = 2000;
    private int historyFlushSeconds = 30;
    private int historyMaxPlayers = 5000;
    private int historyRetentionDays = 30;

    private boolean testServerEnabled = false;
    private String testServerWorld = "oculusai_test";
    private int testServerScoreboardTicks = 100;
    private int testServerModelRefreshSeconds = 30;

    private boolean analysisEnabled = true;
    private boolean probabilityPercent = false;
    private boolean checksEnabled = true;
    private volatile boolean motionFlagsEnabled = true;
    private boolean checkTestMode = true;
    private long checkAlertCooldownMs = 5000L;
    private int checkConfirmations = 2;
    private boolean wallCheckEnabled = true;
    private double wallCheckMaxDistance = 6.0D;
    private long checkWallCooldownMs = 5000L;
    private boolean checkWallTestOnly = false;
    private boolean hitboxCheckEnabled = true;
    private double hitboxMaxDistance = 6.0D;
    private double hitboxMargin = 0.03D;
    private double hitboxMaxAngle = 25.0D;
    private boolean hitboxDebug = false;
    private long checkHitboxCooldownMs = 5000L;
    private boolean checkHitboxTestOnly = false;
    private boolean checkAimEnabled = true;
    private int checkAimSmoothWindows = DEFAULT_AIM_SMOOTH_WINDOWS;
    private int checkAimConfirmations = 1;
    private long checkAimCooldownMs = DEFAULT_AIM_ALERT_COOLDOWN_MS;
    private boolean checkAimTestOnly = false;
    private boolean checkAimResetAfterCombat = true;
    private long checkAimResetAfterMs = 8000L;

    private boolean replayEnabled = true;
    private int replaySeconds = 8;
    private int replayRadius = 10;
    private long replayCombatMs = 4000L;
    private int replayMaxKb = 1024;

    private boolean packEnabled = true;
    private String packUrl = "";
    private String packSha1 = "auto";
    private boolean packArenaOnly = true;
    private boolean packRequired = false;
    private String packPrompt = "";

    private boolean mitigationEnabled = true;
    private boolean mitigationOnlyPlayers = true;
    private double mitigationStartAt = 4.5D;
    private double mitigationFullAt = 9.0D;
    private double mitigationMinMultiplier = 0.0D;
    private double mitigationCancelAt = 9.0D;
    private double mitigationCancelProb = 0.0D;
    private double mitigationCancelChance = 1.0D;

    public Config(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        load();
    }

    @Override
    public void reload() {
        load();
    }

    private void load() {
        FileConfiguration config = plugin.getConfig();

        prefix = config.getString("prefix", "");
        language = config.getString("language", "ru");
        site = stripTrailingSlash(config.getString("api.site", "https://oculusai.space"));
        String url = config.getString("api.url", "");
        apiUrl = sanitizeUrl(url == null || url.isBlank() ? site : url);
        String arena = config.getString("api.arena-url", "");
        arenaUrl = arena == null || arena.isBlank() ? apiUrl : sanitizeUrl(arena);
        apiTimeoutMs = Math.max(250, Math.min(60_000,
                config.getInt("api.timeout-ms", 5000)));
        apiKey = config.getString("api.key", "");
        datasetKey = config.getString("api.dataset-key", "");

        analysisEnabled = config.getBoolean("analysis.enabled", true);
        probabilityPercent = config.getBoolean("display.probability-percent", false);
        me.everyone.oculusai.core.text.Msg.probabilityPercent(probabilityPercent);
        windowTicks = Math.max(3, config.getInt("analysis.window-ticks", 20));
        minAttacks = config.getInt("analysis.min-attacks", 1);
        combatTicks = config.getInt("analysis.combat-ticks", 40);
        minRotation = config.getDouble("analysis.min-rotation", 5.0D);
        minAttackRotation = config.getDouble("analysis.min-attack-rotation", 2.5D);
        runningHorizon = Math.max(0, config.getInt("analysis.running-horizon", 15));
        smoothWindows = Math.max(1, config.getInt("buffer.smooth-windows", DEFAULT_AIM_SMOOTH_WINDOWS));
        updateEnabled = config.getBoolean("update.enabled", true);
        updateDownload = config.getBoolean("update.download", true);
        updateCheckHours = Math.max(1, config.getInt("update.check-hours", 6));
        updateRemindSeconds = Math.max(0, config.getInt("update.remind-seconds", 15));

        bufferMode = me.everyone.oculusai.detection.stats.SuspicionBuffer.normaliseMode(
                config.getString("buffer.mode", me.everyone.oculusai.detection.stats.SuspicionBuffer.DEFAULT_MODE));
        suspicion = clamp(config.getDouble("buffer.suspicion", DEFAULT_SUSPICION), 0.0D, 1.0D);
        gain = Math.max(0.01D, config.getDouble("buffer.gain", DEFAULT_BUFFER_GAIN));
        decay = Math.max(0.01D, config.getDouble("buffer.decay", DEFAULT_BUFFER_DECAY));
        bufferLeak = clamp(config.getDouble("buffer.leak", 0.4D), 0.0D, 0.95D);
        bufferMax = Math.max(0.1D, config.getDouble("buffer.max", DEFAULT_BUFFER_MAX));
        bufferMaxStep = Math.max(0.0D, config.getDouble("buffer.max-step", DEFAULT_BUFFER_MAX_STEP));
        alertAt = Math.max(0.0D, config.getDouble("buffer.alert-at", DEFAULT_ALERT_AT));
        punishAt = Math.max(alertAt, config.getDouble("buffer.punish-at", DEFAULT_PUNISH_AT));
        alertCooldownMs = Math.max(0L, config.getLong("buffer.alert-cooldown-ms", DEFAULT_AIM_ALERT_COOLDOWN_MS));
        alertSound = config.getString("buffer.alert-sound", "BLOCK_NOTE_BLOCK_BELL");
        alertSoundVolume = (float) config.getDouble("buffer.alert-sound-volume", 1.0D);
        alertSoundPitch = (float) config.getDouble("buffer.alert-sound-pitch", 1.2D);
        alertSymbol = config.getString("display.alert-symbol", "⚠");

        punishmentEnabled = config.getBoolean("punishment.enabled", true);
        punishmentCommand = config.getString("punishment.command", "");
        punishmentBroadcast = config.getString("punishment.broadcast", "");
        punishmentCooldownMs = Math.max(0L,
                config.getLong("punishment.cooldown-ms", 60_000L));
        punishmentSkipWhileRecording =
                config.getBoolean("punishment.skip-while-recording", true);
        punishmentStrip = config.getBoolean("punishment.strip", false);
        punishmentBanAfter = Math.max(0, config.getInt("punishment.ban-after", 0));
        punishmentBanCommand = config.getString("punishment.ban-command", "");
        String kickMessage = config.getString("punishment.kick-message", DEFAULT_KICK_MESSAGE);
        punishmentKickMessage = kickMessage.isBlank() || kickMessage.trim().equals("Cheat detected")
                ? DEFAULT_KICK_MESSAGE : kickMessage;
        punishmentAnimation = Animations.normalise(config.getString("punishment.animation", Animations.RANDOM));

        progressSeconds = config.getInt("recording.progress-seconds", 15);
        monitorPvpSeconds = Math.max(1, config.getInt("monitor.pvp-seconds", 5));
        monitorEnabled = config.getBoolean("monitor.enabled", false);
        actionBarFormat = config.getString("display.actionbar", "");
        hologramLines = config.getInt("display.hologram-lines", 6);
        hologramSeconds = config.getInt("display.hologram-seconds", 30);
        hologramOffset = config.getDouble("display.hologram-offset", 1.1D);

        historyKeep = Math.max(1, config.getInt("history.keep", 2000));
        historyFlushSeconds = Math.max(1, config.getInt("history.flush-seconds", 30));
        historyMaxPlayers = Math.max(0, config.getInt("history.max-players", 5000));
        historyRetentionDays = Math.max(0, config.getInt("history.retention-days", 30));

        testServerEnabled = config.getBoolean("test-server.enabled", false);
        testServerWorld = config.getString("test-server.world", "oculusai_test");
        testServerScoreboardTicks = Math.max(20, config.getInt("test-server.scoreboard-refresh-ticks", 100));
        testServerModelRefreshSeconds = Math.max(5, config.getInt("test-server.model-refresh-seconds", 30));

        checksEnabled = config.getBoolean("checks.enabled", true);
        warnRetiredChecks(config);
        motionFlagsEnabled = config.getBoolean("checks.motion-flags", true);
        checkTestMode = config.getBoolean("checks.test-mode", true);
        checkAlertCooldownMs = Math.max(0L, config.getLong("checks.alert-cooldown-ms", 5000L));
        checkConfirmations = Math.max(1, config.getInt("checks.confirmations", 2));
        wallCheckEnabled = config.getBoolean("checks.wall.enabled", true);
        wallCheckMaxDistance = Math.max(0.5D, config.getDouble("checks.wall.max-distance", 6.0D));
        checkWallCooldownMs = Math.max(0L, config.getLong(
                "checks.wall.cooldown-ms", checkAlertCooldownMs));
        checkWallTestOnly = config.getBoolean("checks.wall.test-only", false);
        hitboxCheckEnabled = config.getBoolean("checks.hitbox.enabled", true);
        hitboxMaxDistance = Math.max(0.5D,
                config.getDouble("checks.hitbox.max-distance", 6.0D));
        hitboxMargin = config.getDouble("checks.hitbox.hitbox-margin", 0.28D);
        hitboxMargin = Double.isFinite(hitboxMargin) ? Math.max(0.0D, Math.min(0.45D, hitboxMargin)) : 0.28D;
        hitboxMaxAngle = Math.max(0.0D, Math.min(45.0D,
                config.getDouble("checks.hitbox.max-angle", 25.0D)));
        hitboxDebug = config.getBoolean("checks.hitbox.debug", false);
        checkHitboxCooldownMs = Math.max(0L, config.getLong(
                "checks.hitbox.cooldown-ms", checkAlertCooldownMs));
        checkHitboxTestOnly = config.getBoolean("checks.hitbox.test-only", false);
        checkAimEnabled = config.getBoolean("checks.aim.enabled", true);
        checkAimSmoothWindows = Math.max(1,
                config.getInt("checks.aim.smooth-windows", smoothWindows));
        checkAimConfirmations = Math.max(1, config.getInt("checks.aim.confirmations", 1));
        checkAimCooldownMs = Math.max(0L, config.getLong(
                "checks.aim.cooldown-ms", alertCooldownMs));
        checkAimTestOnly = config.getBoolean("checks.aim.test-only", false);
        checkAimResetAfterCombat = config.getBoolean("checks.aim.reset-after-combat", true);
        checkAimResetAfterMs = Math.max(combatMs(),
                config.getLong("checks.aim.reset-after-ms", 8000L));

        replayEnabled = config.getBoolean("replay.enabled", true);
        replaySeconds = Math.max(1, Math.min(30, config.getInt("replay.seconds", 8)));
        replayRadius = Math.max(2, Math.min(32, config.getInt("replay.radius", 10)));
        replayCombatMs = Math.max(1000L, config.getLong("replay.combat-ms", 4000L));
        replayMaxKb = Math.max(64, Math.min(8192, config.getInt("replay.max-kb", 1024)));

        packEnabled = config.getBoolean("resource-pack.enabled", true);
        packUrl = config.getString("resource-pack.url", "https://oculusai.space/api/v1/resource-pack.zip").trim();
        packSha1 = config.getString("resource-pack.sha1", "auto").trim();
        packArenaOnly = !"all".equalsIgnoreCase(config.getString("resource-pack.send-to", "arena").trim());
        packRequired = config.getBoolean("resource-pack.required", false);
        packPrompt = config.getString("resource-pack.prompt", "");

        mitigationEnabled = config.getBoolean("mitigation.enabled", true);
        mitigationOnlyPlayers = config.getBoolean("mitigation.only-players", true);
        mitigationStartAt = Math.max(0.0D, config.getDouble("mitigation.start-at", 4.5D));
        mitigationFullAt = Math.max(mitigationStartAt, config.getDouble("mitigation.full-at", 9.0D));
        mitigationMinMultiplier = clamp(config.getDouble("mitigation.min-multiplier", 0.0D), 0.0D, 1.0D);
        mitigationCancelAt = Math.max(0.0D, config.getDouble("mitigation.cancel-at", 9.0D));
        mitigationCancelProb = clamp(config.getDouble("mitigation.cancel-prob", 0.0D), 0.0D, 1.0D);
        mitigationCancelChance = clamp(config.getDouble("mitigation.cancel-chance", 1.0D), 0.0D, 1.0D);

    }

    private String stripTrailingSlash(String url) {
        return url != null && url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String sanitizeUrl(String value) {
        String candidate = stripTrailingSlash(value == null ? "" : value.trim());
        try {
            java.net.URI uri = java.net.URI.create(candidate);
            String scheme = uri.getScheme();
            if (uri.getHost() != null && ("https".equalsIgnoreCase(scheme)
                    || ("http".equalsIgnoreCase(scheme) && loopback(uri.getHost())))) {
                return candidate;
            }
        } catch (IllegalArgumentException ignored) {
        }
        plugin.getLogger().warning("api.url must be an https URL (http is accepted for localhost only); using "
                + "https://oculusai.space");
        return "https://oculusai.space";
    }

    private static boolean loopback(String host) {
        return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
    }

    private void warnRetiredChecks(FileConfiguration config) {
        java.util.List<String> retired = new java.util.ArrayList<>();
        for (String key : java.util.List.of("checks.wall.enabled", "checks.hitbox.enabled",
                "checks.motion-flags", "checks.sentinel.enabled")) {
            if (config.getBoolean(key, false)) {
                retired.add(key);
            }
        }
        if (!retired.isEmpty()) {
            plugin.getLogger().warning("These config keys no longer do anything, this build has only the "
                    + "Aim and Crystal checks: " + String.join(", ", retired));
        }
    }

    private static double clamp(double value, double min, double max) {
        if (Double.isNaN(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    public String prefix() {
        return plugin.theme() == null ? prefix : plugin.theme().prefix(prefix);
    }

    public String language() {
        return language;
    }

    public String arenaUrl() {
        return arenaUrl;
    }

    public String apiUrl() {
        return apiUrl;
    }

    public int apiTimeoutMs() {
        return apiTimeoutMs;
    }

    public String site() {
        return site;
    }

    public boolean connected() {
        return !apiKey.isBlank();
    }

    public String apiKey() {
        return apiKey;
    }

    public String datasetKey() {
        return datasetKey.isBlank() ? apiKey : datasetKey;
    }

    public int windowTicks() {
        return windowTicks;
    }

    public int minAttacks() {
        return minAttacks;
    }

    public long combatMs() {
        return combatTicks * 50L;
    }

    public double minRotation() {
        return minRotation;
    }

    public int runningHorizon() {
        return runningHorizon;
    }

    public int smoothWindows() {
        return smoothWindows;
    }

    public boolean updateEnabled() {
        return updateEnabled;
    }

    public boolean updateDownload() {
        return updateDownload;
    }

    public int updateRemindSeconds() {
        return updateRemindSeconds;
    }

    public int updateCheckHours() {
        return updateCheckHours;
    }

    public double minAttackRotation() {
        return minAttackRotation;
    }

    public double suspicion() {
        return suspicion;
    }

    public double gain() {
        return gain;
    }

    public double decay() {
        return decay;
    }

    public String bufferMode() {
        return bufferMode;
    }

    public double bufferLeak() {
        return bufferLeak;
    }

    public double bufferMax() {
        return bufferMax;
    }

    public double bufferMaxStep() {
        return bufferMaxStep;
    }

    public double alertAt() {
        return alertAt;
    }

    public double punishAt() {
        return punishAt;
    }

    public long alertCooldownMs() {
        return alertCooldownMs;
    }

    public String alertSoundName() {
        return alertSound;
    }

    public Sound alertSound() {
        return parseSound(alertSound, Sound.BLOCK_NOTE_BLOCK_BELL);
    }

    public float alertSoundVolume() {
        return alertSoundVolume;
    }

    public float alertSoundPitch() {
        return alertSoundPitch;
    }

    public String alertSymbol() {
        return alertSymbol;
    }

    public boolean punishmentEnabled() {
        return punishmentEnabled;
    }

    public String punishmentKickMessage() {
        return punishmentKickMessage;
    }

    public String punishmentCommand() {
        return punishmentCommand;
    }

    public String punishmentBroadcast() {
        return punishmentBroadcast;
    }

    public long punishmentCooldownMs() {
        return punishmentCooldownMs;
    }

    public boolean punishmentSkipWhileRecording() {
        return punishmentSkipWhileRecording;
    }

    public boolean punishmentStrip() {
        return punishmentStrip;
    }

    public int punishmentBanAfter() {
        return punishmentBanAfter;
    }

    public String punishmentBanCommand() {
        return punishmentBanCommand;
    }

    public String punishmentAnimation() {
        return punishmentAnimation;
    }

    public String actionBarFormat() {
        return actionBarFormat;
    }

    public int hologramLines() {
        return hologramLines;
    }

    public int hologramSeconds() {
        return hologramSeconds;
    }

    public double hologramOffset() {
        return hologramOffset;
    }

    public int progressSeconds() {
        return progressSeconds;
    }

    public long monitorPvpMs() {
        return monitorPvpSeconds * 1000L;
    }

    public boolean monitorEnabled() {
        return monitorEnabled;
    }

    public int historyKeep() {
        return historyKeep;
    }

    public int historyFlushSeconds() {
        return historyFlushSeconds;
    }

    public int historyMaxPlayers() {
        return historyMaxPlayers;
    }

    public int historyRetentionDays() {
        return historyRetentionDays;
    }

    public boolean testServerEnabled() {
        return testServerEnabled;
    }

    public String testServerWorld() {
        return testServerWorld;
    }

    public int testServerScoreboardTicks() {
        return testServerScoreboardTicks;
    }

    public int testServerModelRefreshSeconds() {
        return testServerModelRefreshSeconds;
    }

    public boolean analysisEnabled() {
        return analysisEnabled;
    }

    public boolean probabilityPercent() {
        return probabilityPercent;
    }

    public boolean motionFlagsEnabled() {
        return motionFlagsEnabled;
    }

    public boolean checksEnabled() {
        return checksEnabled;
    }

    public boolean checkTestMode() {
        return checkTestMode;
    }

    public long checkAlertCooldownMs() {
        return checkAlertCooldownMs;
    }

    public int checkConfirmations() {
        return checkConfirmations;
    }

    public boolean wallCheckEnabled() {
        return wallCheckEnabled;
    }

    public double wallCheckMaxDistance() {
        return wallCheckMaxDistance;
    }

    public long checkWallCooldownMs() {
        return checkWallCooldownMs;
    }

    public boolean checkWallTestOnly() {
        return checkWallTestOnly;
    }

    public boolean hitboxCheckEnabled() {
        return hitboxCheckEnabled;
    }

    public double hitboxMaxDistance() {
        return hitboxMaxDistance;
    }

    public double hitboxMargin() {
        return hitboxMargin;
    }

    public double hitboxMaxAngle() {
        return hitboxMaxAngle;
    }

    public boolean hitboxDebug() {
        return hitboxDebug;
    }

    public long checkHitboxCooldownMs() {
        return checkHitboxCooldownMs;
    }

    public boolean checkHitboxTestOnly() {
        return checkHitboxTestOnly;
    }

    public boolean checkAimEnabled() {
        return checkAimEnabled;
    }

    public int checkAimSmoothWindows() {
        return checkAimSmoothWindows;
    }

    public int checkAimConfirmations() {
        return checkAimConfirmations;
    }

    public long checkAimCooldownMs() {
        return checkAimCooldownMs;
    }

    public boolean checkAimTestOnly() {
        return checkAimTestOnly;
    }

    public long checkAimResetAfterMs() {
        return checkAimResetAfterMs;
    }

    public boolean checkAimResetAfterCombat() {
        return checkAimResetAfterCombat;
    }

    public boolean replayEnabled() {
        return replayEnabled;
    }

    public int replaySeconds() {
        return replaySeconds;
    }

    public int replayRadius() {
        return replayRadius;
    }

    public long replayCombatMs() {
        return replayCombatMs;
    }

    public int replayMaxKb() {
        return replayMaxKb;
    }

    public boolean packEnabled() {
        return packEnabled;
    }

    public String packUrl() {
        return packUrl;
    }

    public String packSha1() {
        return packSha1;
    }

    public boolean packArenaOnly() {
        return packArenaOnly;
    }

    public boolean packRequired() {
        return packRequired;
    }

    public String packPrompt() {
        return packPrompt;
    }

    public boolean mitigationEnabled() {
        return mitigationEnabled;
    }

    public boolean mitigationOnlyPlayers() {
        return mitigationOnlyPlayers;
    }

    public double mitigationStartAt() {
        return mitigationStartAt;
    }

    public double mitigationFullAt() {
        return mitigationFullAt;
    }

    public double mitigationMinMultiplier() {
        return mitigationMinMultiplier;
    }

    public double mitigationCancelAt() {
        return mitigationCancelAt;
    }

    public double mitigationCancelProb() {
        return mitigationCancelProb;
    }

    public double mitigationCancelChance() {
        return mitigationCancelChance;
    }

    private Sound parseSound(String value, Sound fallback) {
        Sound resolved = me.everyone.oculusai.core.text.Sounds.find(value);
        return resolved != null ? resolved : fallback;
    }
}
