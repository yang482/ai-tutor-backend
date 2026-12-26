package com.aitutor.adapter.ai;

/** Common OpenAI-compatible effort values. Supported values depend on the Ollama model. */
enum OllamaReasoningEffort {
    NONE("none"),
    LOW("low"),
    MEDIUM("medium"),
    HIGH("high");

    private final String apiValue;

    OllamaReasoningEffort(String apiValue) {
        this.apiValue = apiValue;
    }

    String apiValue() {
        return apiValue;
    }
}
