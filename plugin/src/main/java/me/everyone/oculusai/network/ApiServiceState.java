package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.entity.Player;

/** Holds remote API settings, model catalog choices, and exclusions synced from /plugin/settings. */
public final class ApiServiceState {

    public record SettingsUpdate(boolean modelDisplayChanged, boolean modelIdChanged, boolean newlyDemoted) {}

    private final AnalysisExclusions exclusions = new AnalysisExclusions();
    private volatile Set<Integer> serviceSchemas = Set.of();
    private volatile Boolean predictWantsTicks;
    private volatile int predictWindowTicks;
    private volatile boolean crystalModel;
    private volatile boolean hitsModel;
    private volatile String servicePlan = "";
    private volatile String serviceModel = "";
    private volatile List<ApiClient.ModelChoice> allowedModels = List.of(
            new ApiClient.ModelChoice("fast", "fast", "Oculus Fast", true),
            new ApiClient.ModelChoice("pro", "pro", "Oculus Pro", true));
    private volatile String activeModelId = "";
    private volatile String activeModelChoice = "";
    private volatile String activeModelName = "";
    private volatile boolean datasetAccess;
    private volatile boolean modelDemoted;
    private volatile long planExpiresInSeconds = -1L;
    private volatile String planUntil = "";

    public boolean excluded(Player player) {
        return exclusions.matches(player);
    }

    public int predictWindowTicks(int fallback) {
        int ticks = predictWindowTicks;
        return ticks >= 3 && ticks <= 64 ? ticks : fallback;
    }

    public void updatePredictionWindow(JsonObject response) {
        predictWindowTicks = response.has("predict_window_ticks")
                ? response.get("predict_window_ticks").getAsInt() : 0;
    }

    public boolean predictWantsTicks() {
        Boolean wants = predictWantsTicks;
        return wants == null || wants;
    }

    public void predictWantsTicks(Boolean value) {
        this.predictWantsTicks = value;
    }

    public boolean crystalModel() {
        return crystalModel;
    }

    public boolean hitsModel() {
        return hitsModel;
    }

    public Set<Integer> serviceSchemas() {
        return serviceSchemas;
    }

    public String servicePlan() {
        return servicePlan;
    }

    public String serviceModel() {
        return serviceModel;
    }

    public void serviceModel(String value) {
        this.serviceModel = value;
    }

    public boolean modelDemoted() {
        return modelDemoted;
    }

    public long planExpiresInSeconds() {
        return planExpiresInSeconds;
    }

    public String planUntil() {
        return planUntil;
    }

    public boolean datasetAccess() {
        return datasetAccess;
    }

    public void datasetAccess(boolean value) {
        this.datasetAccess = value;
    }

    public String activeModelId() {
        return activeModelId;
    }

    public String activeModelName() {
        return activeModelName;
    }

    public String activeModelChoice() {
        return activeModelChoice;
    }

    public List<ApiClient.ModelChoice> allowedModels() {
        return allowedModels;
    }

    public boolean updateActiveModel(JsonObject response, String idField, String choiceField, String nameField) {
        if (response.has(choiceField)) {
            activeModelChoice = response.get(choiceField).isJsonNull() ? "" : response.get(choiceField).getAsString();
        }
        if (response.has(nameField)) {
            activeModelName = response.get(nameField).isJsonNull() ? "" : response.get(nameField).getAsString();
        }
        if (response.has(idField)) {
            String previous = activeModelId;
            activeModelId = response.get(idField).isJsonNull() ? "" : response.get(idField).getAsString();
            return !previous.isEmpty() && !previous.equals(activeModelId);
        }
        return false;
    }

    public SettingsUpdate applySettings(JsonObject response) {
        if (response.has("allowed_models") && response.get("allowed_models").isJsonArray()) {
            List<ApiClient.ModelChoice> choices = new ArrayList<>();
            response.getAsJsonArray("allowed_models").forEach(element -> {
                if (!element.isJsonObject()) return;
                JsonObject choice = element.getAsJsonObject();
                if (!choice.has("id") || choice.get("id").isJsonNull()) return;
                String id = choice.get("id").getAsString();
                String cmd = choice.has("command") && !choice.get("command").isJsonNull()
                        ? choice.get("command").getAsString() : id;
                String name = choice.has("name") && !choice.get("name").isJsonNull()
                        ? choice.get("name").getAsString() : id;
                boolean allowed = !choice.has("allowed") || choice.get("allowed").isJsonNull()
                        || choice.get("allowed").getAsBoolean();
                choices.add(new ApiClient.ModelChoice(id, cmd, name, allowed));
            });
            if (!choices.isEmpty()) {
                allowedModels = List.copyOf(choices);
            }
        }
        String prevChoice = activeModelChoice;
        String prevName = activeModelName;
        String prevTier = serviceModel;
        boolean prevDemoted = modelDemoted;
        boolean modelIdChanged = updateActiveModel(response, "active_model_id", "active_model_choice", "active_model_name");
        if (response.has("feature_versions") && response.get("feature_versions").isJsonArray()) {
            Set<Integer> schemas = new LinkedHashSet<>();
            response.getAsJsonArray("feature_versions").forEach(element -> {
                try {
                    schemas.add(element.getAsInt());
                } catch (RuntimeException ignored) {
                }
            });
            serviceSchemas = Set.copyOf(schemas);
        }
        if (response.has("plan") && !response.get("plan").isJsonNull()) {
            servicePlan = response.get("plan").getAsString();
        }
        if (response.has("plan_until")) {
            planUntil = response.get("plan_until").isJsonNull() ? "" : response.get("plan_until").getAsString();
        }
        if (response.has("plan_expires_in_seconds")) {
            planExpiresInSeconds = response.get("plan_expires_in_seconds").isJsonNull()
                    ? -1L : response.get("plan_expires_in_seconds").getAsLong();
        } else {
            planExpiresInSeconds = -1L;
        }
        if (response.has("model_tier") && !response.get("model_tier").isJsonNull()) {
            serviceModel = response.get("model_tier").getAsString();
        }
        boolean displayChanged = !prevChoice.equals(activeModelChoice)
                || !prevName.equals(activeModelName)
                || !prevTier.equals(serviceModel);
        modelDemoted = response.has("model_demoted") && !response.get("model_demoted").isJsonNull()
                && response.get("model_demoted").getAsBoolean();
        updatePredictionWindow(response);
        predictWantsTicks = response.has("predict_wants_ticks")
                && !response.get("predict_wants_ticks").isJsonNull()
                && response.get("predict_wants_ticks").getAsBoolean();
        crystalModel = response.has("crystal_model")
                && !response.get("crystal_model").isJsonNull()
                && response.get("crystal_model").getAsBoolean();
        hitsModel = response.has("hits_model")
                && !response.get("hits_model").isJsonNull()
                && response.get("hits_model").getAsBoolean();
        exclusions.update(response);
        return new SettingsUpdate(displayChanged, modelIdChanged, modelDemoted && !prevDemoted);
    }
}
