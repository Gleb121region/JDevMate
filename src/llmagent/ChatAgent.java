package llmagent;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ChatAgent {
    private static final int MAX_AGENT_TURNS = 8;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    private final AgentConfig config;
    private final AgentContext context;
    private final boolean reviewOnly;
    private final AgentTools tools;

    ChatAgent(AgentConfig config, AgentContext context, boolean reviewOnly) {
        this.config = config;
        this.context = context;
        this.reviewOnly = reviewOnly;
        this.tools = new AgentTools(context, reviewOnly);
    }

    ChatResult run(List<Map<String, Object>> messages, String userMessage) throws IOException {
        List<Map<String, Object>> history = new ArrayList<Map<String, Object>>(messages);
        Map<String, Object> userTurn = message("user", userMessage);
        history.add(userTurn);
        List<Map<String, Object>> requestHistory = new ArrayList<Map<String, Object>>(messages);
        int systemIndex = !requestHistory.isEmpty()
                && "system".equals(requestHistory.get(0).get("role")) ? 1 : 0;
        if (systemIndex == 1) {
            Map<String, Object> enrichedSystem = new LinkedHashMap<String, Object>(requestHistory.get(0));
            String baseInstructions = text(enrichedSystem.get("content"), "");
            enrichedSystem.put("content", baseInstructions + "\n\n" + tools.projectProfile());
            requestHistory.set(0, enrichedSystem);
        } else {
            requestHistory.add(0, message("system", tools.projectProfile()));
        }
        requestHistory.add(userTurn);
        String finalText = "";

        for (int turn = 0; turn < MAX_AGENT_TURNS; turn++) {
            Map<String, Object> response = request(requestHistory);
            List<Object> choices = Json.array(response.get("choices"));
            if (choices.isEmpty()) {
                throw new IOException(Messages.NO_CHOICES.text());
            }
            Map<String, Object> choice = Json.object(choices.get(0));
            Map<String, Object> assistant = Json.object(choice.get("message"));
            Object toolCallsValue = assistant.get("tool_calls");
            if (!(toolCallsValue instanceof List) || ((List<?>) toolCallsValue).isEmpty()) {
                finalText = content(assistant.get("content"));
                Map<String, Object> assistantTurn = assistantMessage(assistant);
                history.add(assistantTurn);
                requestHistory.add(assistantTurn);
                return new ChatResult(history, finalText, tools.getPendingEdits(), tools.getEvents());
            }

            Map<String, Object> assistantTurn = assistantMessage(assistant);
            history.add(assistantTurn);
            requestHistory.add(assistantTurn);
            for (Object callValue : Json.array(toolCallsValue)) {
                Map<String, Object> call = Json.object(callValue);
                String callId = text(call.get("id"), "tool-call-" + turn);
                Map<String, Object> function = Json.object(call.get("function"));
                String name = text(function.get("name"), "");
                String arguments = text(function.get("arguments"), "{}");
                Map<String, Object> parsed = Json.object(Json.parse(arguments));
                String result = tools.execute(name, parsed);
                Map<String, Object> toolTurn = toolMessage(callId, result);
                history.add(toolTurn);
                requestHistory.add(toolTurn);
            }
        }

        finalText = Messages.LIMIT.format(MAX_AGENT_TURNS);
        history.add(message("assistant", finalText));
        return new ChatResult(history, finalText, tools.getPendingEdits(), tools.getEvents());
    }

    private Map<String, Object> request(List<Map<String, Object>> history) throws IOException {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("model", config.getModel());
        body.put("messages", history);
        body.put("tools", toolSchemas(reviewOnly));
        body.put("tool_choice", "auto");

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(config.getEndpoint()).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(180000);
            connection.setDoOutput(true);
            connection.setUseCaches(false);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            if (config.getApiKey() != null && !config.getApiKey().trim().isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + config.getApiKey().trim());
            }
            byte[] payload = Json.stringify(body).getBytes(StandardCharsets.UTF_8);
            connection.setFixedLengthStreamingMode(payload.length);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(payload);
            }

            int status = connection.getResponseCode();
            InputStream responseStream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
            String responseText = readResponse(responseStream);
            if (status < 200 || status >= 300) {
                throw new IOException(Messages.API_ERROR.format(status, truncate(responseText, 1200)));
            }
            try {
                return Json.object(Json.parse(responseText));
            } catch (IllegalArgumentException e) {
                throw new IOException(Messages.INVALID_JSON.format(e.getMessage()));
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private List<Map<String, Object>> toolSchemas(boolean readOnly) {
        List<Map<String, Object>> schemas = new ArrayList<Map<String, Object>>();
        schemas.add(tool("list_files", "List text source files in a project directory (maximum 200 paths).",
                objectSchema(optionalString("path", "Project-relative directory. Empty means the project root."))));
        schemas.add(tool("read_file", "Read a text source file inside the active project (maximum 120,000 characters).",
                objectSchema(requiredString("path", "Project-relative file path."))));
        schemas.add(tool("search_text", "Search for a literal phrase in project source files (maximum 40 matches).",
                objectSchema(requiredString("query", "Literal text to find."),
                        optionalString("path", "Project-relative file or directory; empty means the project root."))));
        schemas.add(tool("find_ide_libraries", "Search libraries already shipped with the installed Oracle JDeveloper product. "
                        + "Use this before adding framework APIs such as SOAP/JAX-WS or Servlets. "
                        + "Returns opaque references and short descriptions; it never downloads libraries or exposes local catalog paths. "
                        + "Typical matches are JAX-WS Client for SOAP clients, JAX-WS Web Services for SOAP services, "
                        + "Servlet Runtime for servlet APIs, and Java EE for broader Java EE APIs.",
                objectSchema(requiredString("query", "Technology or purpose, for example SOAP, JAX-WS, Servlet, or Java EE."))));
        if (!readOnly) {
            schemas.add(tool("propose_edit", "Prepare one exact text replacement in an existing source file. "
                        + "If the user supplied selected code and this is the target file, use that exact selected text as old_text. "
                        + "Preserve the surrounding indentation and line-ending style; do not reformat code outside the replacement. "
                        + "The user must approve the diff in the IDE before any file is written.",
                objectSchema(requiredString("path", "Project-relative source file path."),
                        requiredString("old_text", "Exact current source fragment; must occur once."),
                        requiredString("new_text", "Replacement source fragment."))));
            schemas.add(tool("propose_create_file", "Prepare a new text source file inside the active project. "
                        + "The path must be project-relative. Existing files are never overwritten. "
                        + "The user must approve the proposal in the IDE before the file is created.",
                objectSchema(requiredString("path", "Project-relative path, for example src/example/Hello.java."),
                        requiredString("content", "Complete contents of the new source file."))));
            schemas.add(tool("propose_add_library", "Prepare a proposal to add an existing bundled JDeveloper library to the active project. "
                            + "Use only a library_ref returned by find_ide_libraries. Do not copy jars or alter the library definition. "
                            + "The project classpath changes only after the user clicks Apply.",
                    objectSchema(requiredString("library_ref", "Opaque library reference returned by find_ide_libraries."),
                            optionalString("reason", "Why this API/library is needed for the requested implementation."))));
            schemas.add(tool("propose_jaxws_support", "Prepare the built-in JDeveloper 12c SOAP service-runner setup for the active project. "
                            + "Adds the WebServices technology to the project's existing technology scope and, only if missing, "
                            + "creates the minimal web-content WEB-INF/web.xml. Existing technology keys and existing web.xml are preserved. "
                            + "This proposal does not deploy the service; project changes happen only after the user clicks Apply.",
                    objectSchema(optionalString("reason", "Why this project needs the JDeveloper JAX-WS web-service run target."))));
        }
        return schemas;
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> parameters) {
        Map<String, Object> function = new LinkedHashMap<String, Object>();
        function.put("name", name);
        function.put("description", description);
        function.put("parameters", parameters);
        Map<String, Object> tool = new LinkedHashMap<String, Object>();
        tool.put("type", "function");
        tool.put("function", function);
        return tool;
    }

    @SafeVarargs
    private static Map<String, Object> objectSchema(Map<String, Object>... properties) {
        Map<String, Object> propertyMap = new LinkedHashMap<String, Object>();
        List<String> required = new ArrayList<String>();
        for (Map<String, Object> property : properties) {
            for (Map.Entry<String, Object> entry : property.entrySet()) {
                Map<String, Object> definition = new LinkedHashMap<String, Object>(Json.object(entry.getValue()));
                if (Boolean.TRUE.equals(definition.remove("_required"))) {
                    required.add(entry.getKey());
                }
                propertyMap.put(entry.getKey(), definition);
            }
        }
        Map<String, Object> schema = new LinkedHashMap<String, Object>();
        schema.put("type", "object");
        schema.put("properties", propertyMap);
        schema.put("required", required);
        schema.put("additionalProperties", Boolean.FALSE);
        return schema;
    }

    private static Map<String, Object> requiredString(String name, String description) {
        Map<String, Object> schema = stringProperty(description);
        schema.put("_required", Boolean.TRUE);
        return singleton(name, schema);
    }

    private static Map<String, Object> optionalString(String name, String description) {
        return singleton(name, stringProperty(description));
    }

    private static Map<String, Object> stringProperty(String description) {
        Map<String, Object> property = new LinkedHashMap<String, Object>();
        property.put("type", "string");
        property.put("description", description);
        return property;
    }

    private static Map<String, Object> singleton(String key, Object value) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put(key, value);
        return result;
    }

    private static Map<String, Object> message(String role, String content) {
        Map<String, Object> message = new LinkedHashMap<String, Object>();
        message.put("role", role);
        message.put("content", content);
        return message;
    }

    private static Map<String, Object> toolMessage(String callId, String content) {
        Map<String, Object> message = message("tool", content);
        message.put("tool_call_id", callId);
        return message;
    }

    private static Map<String, Object> assistantMessage(Map<String, Object> response) {
        Map<String, Object> message = new LinkedHashMap<String, Object>();
        message.put("role", "assistant");
        if (response.containsKey("content")) {
            message.put("content", response.get("content"));
        }
        if (response.containsKey("tool_calls")) {
            message.put("tool_calls", response.get("tool_calls"));
        }
        return message;
    }

    private static String content(Object value) {
        if (value == null) {
            return Messages.EMPTY_REPLY.text();
        }
        return value instanceof String ? (String) value : Json.stringify(value);
    }

    private static String text(Object value, String fallback) {
        return value instanceof String ? (String) value : fallback;
    }

    private static String readResponse(InputStream input) throws IOException {
        if (input == null) {
            return "";
        }
        try (InputStream stream = input; ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = stream.read(buffer)) != -1) {
                if (output.size() + count > MAX_RESPONSE_BYTES) {
                    throw new IOException(Messages.RESPONSE_TOO_LARGE.text());
                }
                output.write(buffer, 0, count);
            }
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String truncate(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit) + "…";
    }

    static final class ChatResult {
        private final List<Map<String, Object>> history;
        private final String answer;
        private final List<PendingEdit> pendingEdits;
        private final List<String> events;

        ChatResult(List<Map<String, Object>> history, String answer,
                   List<PendingEdit> pendingEdits, List<String> events) {
            this.history = history;
            this.answer = answer;
            this.pendingEdits = pendingEdits;
            this.events = events;
        }

        List<Map<String, Object>> getHistory() {
            return history;
        }

        String getAnswer() {
            return answer;
        }

        List<PendingEdit> getPendingEdits() {
            return pendingEdits;
        }

        List<String> getEvents() {
            return events;
        }
    }
}
