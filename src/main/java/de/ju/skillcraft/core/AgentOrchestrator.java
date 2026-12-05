package de.ju.skillcraft.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.ju.skillcraft.plugin.SkillPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class AgentOrchestrator {
    private static final String SYSTEM_PROMPT = """
            Du bist ein hilfreicher Assistent mit Zugriff auf Werkzeuge.
            Nutze die bereitgestellten Werkzeuge, um Anfragen präzise zu beantworten.
            Wenn dir ein passendes Werkzeug fehlt, antworte ausschließlich mit [MISSING_SKILL].
            """;

    private final LLMClient client;
    private final PluginRegistry registry;
    private final SandboxExecutor executor;
    private final ObjectMapper objectMapper;
    private final int maxIterations;

    public AgentOrchestrator(LLMClient client, PluginRegistry registry, SandboxExecutor executor, int maxIterations) {
        this.client = client;
        this.registry = registry;
        this.executor = executor;
        this.objectMapper = new ObjectMapper();
        this.maxIterations = maxIterations;
    }

    public String processUserPrompt(String prompt) {
        List<Message> history = new ArrayList<>();
        history.add(Message.system(SYSTEM_PROMPT));
        history.add(Message.user(prompt));

        return runAgentLoop(history);
    }

    private String runAgentLoop(List<Message> history) {
        for (int i = 0; i < maxIterations; i++) {
            List<ToolSchema> tools = registry.exportAllAsToolSchema();
            LLMResponse response = client.chat(history, tools);

            if (response.skillMissing()) {
                // TODO: SkillSynthesizer aufrufen, neuen Skill in registry speichern und mit continue fortfahren
                return "Für diese Aufgabe fehlt mir aktuell noch ein passendes Werkzeug.";
            }

            if (response.hasToolCalls()) {
                history.add(Message.assistantToolCalls(response.content(), response.toolCalls()));

                for (LLMResponse.ToolCall toolCall : response.toolCalls()) {
                    String jsonResult = executeToolCall(toolCall);
                    history.add(Message.toolResult(toolCall.id(), jsonResult));
                }
                continue;
            }

            if (response.content() != null && !response.content().isBlank()) {
                return response.content();
            }
        }

        return "Abbruch: Die maximale Anzahl von " + maxIterations + " Schritten wurde erreicht.";
    }

    private String executeToolCall(LLMResponse.ToolCall toolCall) {
        Optional<SkillPlugin> plugin = registry.getPlugin(toolCall.toolName());

        Map<String, Object> result = plugin.map(skillPlugin -> executor.executeSafely(skillPlugin, toolCall.arguments())).orElseGet(() -> Map.of("status", "error", "message", "Unbekanntes Werkzeug: '" + toolCall.toolName() + "' existiert nicht."));

        return serializeToJson(result);
    }

    private String serializeToJson(Map<String, Object> result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (JsonProcessingException e) {
            return "{\"status\": \"error\", \"message\": \"Ergebnis konnte nicht als JSON serialisiert werden.\"}";
        }
    }
}