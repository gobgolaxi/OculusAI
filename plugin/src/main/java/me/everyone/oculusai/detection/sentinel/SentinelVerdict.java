package me.everyone.oculusai.detection.sentinel;

import java.util.List;

public record SentinelVerdict(
        double probability,
        String label,
        List<String> topReasons,
        String modelId,
        long updatedAtMs
) {
    public SentinelVerdict {
        label = label == null ? "CLEAN" : label;
        topReasons = topReasons == null ? List.of() : List.copyOf(topReasons);
        modelId = modelId == null ? "" : modelId;
    }

    public String reasonsSummary() {
        return topReasons.isEmpty() ? "—" : String.join(", ", topReasons);
    }
}
