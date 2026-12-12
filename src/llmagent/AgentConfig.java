package llmagent;

import java.util.prefs.Preferences;

final class AgentConfig {
    static final String DEFAULT_ENDPOINT = "http://localhost:11434/v1/chat/completions";
    static final String DEFAULT_MODEL = "qwen3:8b";

    private final String endpoint;
    private final String model;
    private final String apiKey;

    AgentConfig(String endpoint, String model, String apiKey) {
        this.endpoint = endpoint;
        this.model = model;
        this.apiKey = apiKey;
    }

    static AgentConfig load() {
        Preferences preferences = Preferences.userNodeForPackage(AgentConfig.class);
        String endpoint = preferences.get("endpoint", DEFAULT_ENDPOINT);
        return new AgentConfig(endpoint, preferences.get("model", DEFAULT_MODEL), environmentKey(endpoint));
    }

    String getEndpoint() {
        return endpoint;
    }

    String getModel() {
        return model;
    }

    String getApiKey() {
        return apiKey;
    }

    AgentConfig with(String newEndpoint, String newModel, String newApiKey) {
        Preferences preferences = Preferences.userNodeForPackage(AgentConfig.class);
        preferences.put("endpoint", newEndpoint);
        preferences.put("model", newModel);
        return new AgentConfig(newEndpoint, newModel, newApiKey);
    }

    // Bind environment credentials to their intended server, including after an IDE restart.
    private static String environmentKey(String endpoint) {
        String key = null;
        if (endpoint.equals(System.getenv("LLM_API_ENDPOINT"))) {
            key = System.getenv("LLM_API_KEY");
        }
        if ((key == null || key.trim().isEmpty())
                && "https://api.openai.com/v1/chat/completions".equals(endpoint)) {
            key = System.getenv("OPENAI_API_KEY");
        }
        return key == null ? "" : key.trim();
    }
}
