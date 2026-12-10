package com.example.ai101.ollama;

import java.util.List;

/** Response bodies of GET /api/models. */
public final class ModelsApi {

    private ModelsApi() {}

    /**
     * One installed model, from Ollama's /api/tags, /api/show and /api/ps.
     *
     * @param capabilities   e.g. completion (can chat), tools, thinking, vision, embedding
     * @param thinkingValues what "think" accepts: [true, false] = on/off, or named levels like "low"; null if unknown
     * @param memoryGb       memory used now, if loaded (weights plus room for the context)
     */
    public record ModelInfo(String name, String family, String parameterSize, long parameters, String quantization,
                            double fileSizeGb, long maxContextTokens, List<String> capabilities,
                            List<Object> thinkingValues, String license, boolean canChat, boolean loaded,
                            Double memoryGb) {}

    public record Catalog(String defaultModel, int maxLoaded, List<ModelInfo> models) {}
}
