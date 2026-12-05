package de.ju.skillcraft.core;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.*;

public class OpenAiCompatibleClient implements LLMClient {
    private final String endpointUrl;
    private final String apiKey;
    private final String model;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public OpenAiCompatibleClient(String endpointUrl, String apiKey, String model) {
        this.endpointUrl = endpointUrl;
        this.apiKey = apiKey;
        this.model = model;
        this.httpClient = HttpClient.newHttpClient();
        this.objectMapper = new ObjectMapper();
    }

    @Override
    public LLMResponse chat(List<Message> messages, List<ToolSchema> tools) {
        try {
            Map<String, Object> requestBody = new LinkedHashMap<>();
            requestBody.put("model", model);
            requestBody.put("messages", mapMessages(messages));

            if (tools != null && !tools.isEmpty()) {
                requestBody.put("tools", mapTools(tools));
            }

            String jsonBody = objectMapper.writeValueAsString(requestBody);

            HttpRequest request = HttpRequest.newBuilder().uri(URI.create(endpointUrl)).header("Content-Type", "application/json").header("Authorization", "Bearer " + apiKey).POST(HttpRequest.BodyPublishers.ofString(jsonBody)).build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() >= 400) {
                throw new RuntimeException("LLM-API Fehler (" + response.statusCode() + "): " + response.body());
            }

            return parseResponse(response.body());

        } catch (Exception e) {
            throw new RuntimeException("Fehler bei der Kommunikation mit dem LLM: " + e.getMessage(), e);
        }
    }

    private List<Object> mapMessages(List<Message> messages) {
        List<Object> mapped = new ArrayList<>();
        for (Message msg : messages) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("role", msg.role().name().toLowerCase());

            if (msg.content() != null) {
                m.put("content", msg.content());
            }
            if (msg.toolCallId() != null) {
                m.put("tool_call_id", msg.toolCallId());
            }
            if (msg.toolCalls() != null && !msg.toolCalls().isEmpty()) {
                List<Object> calls = new ArrayList<>();
                for (LLMResponse.ToolCall tc : msg.toolCalls()) {
                    try {
                        calls.add(Map.of("id", tc.id(), "type", "function", "function", Map.of("name", tc.toolName(), "arguments", objectMapper.writeValueAsString(tc.arguments()))));
                    } catch (Exception ignored) {
                    }
                }
                m.put("tool_calls", calls);
            }
            mapped.add(m);
        }
        return mapped;
    }

    private List<Object> mapTools(List<ToolSchema> tools) {
        List<Object> mapped = new ArrayList<>();
        for (ToolSchema tool : tools) {
            mapped.add(Map.of("type", "function", "function", Map.of("name", tool.name(), "description", tool.description(), "parameters", tool.parameters())));
        }
        return mapped;
    }

    private LLMResponse parseResponse(String responseBody) throws Exception {
        JsonNode root = objectMapper.readTree(responseBody);
        JsonNode messageNode = root.path("choices").get(0).path("message");

        String content = messageNode.hasNonNull("content") ? messageNode.get("content").asText() : null;
        boolean skillMissing = content != null && content.contains("[MISSING_SKILL]");

        List<LLMResponse.ToolCall> toolCalls = new ArrayList<>();
        JsonNode toolCallsNode = messageNode.path("tool_calls");

        if (toolCallsNode.isArray() && !toolCallsNode.isEmpty()) {
            for (JsonNode tcNode : toolCallsNode) {
                String id = tcNode.path("id").asText();
                String name = tcNode.path("function").path("name").asText();
                JsonNode argsNode = tcNode.path("function").path("arguments");

                Map<String, Object> args = argsNode.isTextual() ? objectMapper.readValue(argsNode.asText("{}"), new TypeReference<>() {
                }) : objectMapper.convertValue(argsNode, new TypeReference<>() {
                });

                toolCalls.add(new LLMResponse.ToolCall(id, name, args));
            }
        } else if (content != null && content.trim().startsWith("{") && content.trim().endsWith("}")) {
            try {
                JsonNode inlineJson = objectMapper.readTree(content.trim());
                if (inlineJson.has("name") && inlineJson.has("arguments")) {
                    String name = inlineJson.get("name").asText();
                    JsonNode argsNode = inlineJson.get("arguments");
                    Map<String, Object> args = argsNode.isObject() ? objectMapper.convertValue(argsNode, new TypeReference<>() {
                    }) : Map.of();

                    String generatedId = "call_" + UUID.randomUUID().toString().substring(0, 8);
                    toolCalls.add(new LLMResponse.ToolCall(generatedId, name, args));
                    content = null;
                }
            } catch (Exception ignored) {
            }
        } else if (content != null && content.contains("\"name\"") && content.contains("\"arguments\"")) {
            int nameIndex = content.indexOf("\"name\"");
            int jsonStart = content.lastIndexOf('{', nameIndex);
            int jsonEnd = content.lastIndexOf('}');

            if (jsonStart != -1 && jsonEnd > jsonStart) {
                String jsonCandidate = content.substring(jsonStart, jsonEnd + 1);
                try {
                    JsonNode inlineJson = objectMapper.readTree(jsonCandidate);
                    if (inlineJson.has("name") && inlineJson.has("arguments")) {
                        String name = inlineJson.get("name").asText();
                        JsonNode argsNode = inlineJson.get("arguments");
                        Map<String, Object> args = argsNode.isObject() ? objectMapper.convertValue(argsNode, new TypeReference<>() {
                        }) : Map.of();

                        String generatedId = "call_" + UUID.randomUUID().toString().substring(0, 8);
                        toolCalls.add(new LLMResponse.ToolCall(generatedId, name, args));
                        content = null; // Wichtig: Nicht als finale Textantwort ausgeben!
                    }
                } catch (Exception ignored) {
                    // Kein gültiges Tool-Call-JSON -> als normalen Text behandeln
                }
            }
        }

        return new LLMResponse(content, toolCalls, skillMissing);
    }
}