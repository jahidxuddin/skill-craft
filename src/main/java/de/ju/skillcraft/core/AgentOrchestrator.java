package de.ju.skillcraft.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.ju.skillcraft.jit.SkillSynthesizer;
import de.ju.skillcraft.plugin.SkillPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.regex.Pattern;

public class AgentOrchestrator {
    private static final Pattern EXECUTABLE_TASK_PATTERN = Pattern.compile(
            "(?iu)\\b(?:als\\s+(?:skill|werkzeug|tool)|berechne|berechnen|generiere|generieren|erzeuge|erstellen|erstelle|konvertiere|konvertieren|wandle|wandele|verschlüssele|verschluessle|signiere|hashe|hmac|ermittle|ermitteln|messe|messen|prüfe|pruefe|compute|calculate|generate|create|convert|encrypt|decrypt|sign|hash|measure)\\b"
    );
    private static final Set<String> GENERIC_TERMS = Set.of(
            "als", "aber", "also", "auf", "aus", "berechne", "berechnen", "calculate", "compute", "create", "das", "der", "des", "die", "diese", "dieser", "diesen", "ein", "eine", "einem", "einen", "einer", "eines", "erstellen", "erzeuge", "erzeugen", "exakt", "for", "from", "fuer", "für", "generiere", "generieren", "gerade", "gib", "how", "ich", "im", "in", "is", "ist", "mit", "meine", "meinem", "meiner", "mein", "nach", "oder", "please", "the", "und", "using", "value", "values", "vom", "von", "was", "wie", "wieviel", "wieviele", "wird", "with", "wurde", "zu", "zum", "zur", "currently", "aktuell", "derzeit", "schon", "lange", "viele", "mindestens", "genau", "wert", "werte", "ergebnis", "sekunden", "active", "aktiv", "belegt", "jetzt", "thread", "threads", "tool", "skill", "werkzeug", "plugin", "antwort", "output", "result"
    );

    private static final String SYSTEM_PROMPT = """
            Du bist ein hilfreicher Assistent mit Zugriff auf Werkzeuge.
            Prüfe bei jeder Anfrage ZUERST gründlich alle bereitgestellten Werkzeuge. Wenn ein vorhandenes Werkzeug die Aufgabe ausführen kann (auch mit anderen Zahlen oder Parametern), rufe es auf.
            Wenn der Nutzer eine konkrete Aufgabe ausführen lassen will (z. B. berechnen, generieren, hashen, konvertieren, signieren oder Laufzeitwerte messen) und kein vorhandenes Werkzeug dafür geeignet ist, antworte ausschließlich mit [MISSING_SKILL].
            Simuliere keine Werkzeugausführung, erfinde keine Ergebnisse und liefere bei solchen Aufgaben keine Beispielprogramme, Befehle oder Anleitungen. Begrüßungen und allgemeine Erklärungsfragen darfst du direkt beantworten.
            Formuliere Tool-Ergebnisse in deiner finalen Antwort immer als verständlichen deutschen Text und gib niemals rohes JSON zurück.
            """;

    private final LLMClient client;
    private final PluginRegistry registry;
    private final SandboxExecutor executor;
    private final SkillSynthesizer synthesizer;
    private final ObjectMapper objectMapper;
    private final int maxIterations;

    public AgentOrchestrator(LLMClient client, PluginRegistry registry, SandboxExecutor executor, int maxIterations) {
        this(client, registry, executor, null, maxIterations);
    }

    public AgentOrchestrator(LLMClient client, PluginRegistry registry, SandboxExecutor executor, SkillSynthesizer synthesizer, int maxIterations) {
        this.client = Objects.requireNonNull(client, "client darf nicht null sein");
        this.registry = Objects.requireNonNull(registry, "registry darf nicht null sein");
        this.executor = Objects.requireNonNull(executor, "executor darf nicht null sein");
        this.synthesizer = synthesizer;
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
        boolean skillSynthesizedInCurrentRun = false;
        String originalTaskDescription = extractLatestUserPrompt(history);

        for (int i = 0; i < maxIterations; i++) {
            List<ToolSchema> tools = registry.exportAllAsToolSchema();
            LLMResponse response = client.chat(history, tools);

            boolean missingToolForExecutableTask = synthesizer != null
                    && !skillSynthesizedInCurrentRun
                    && !response.hasToolCalls()
                    && isExecutableTask(originalTaskDescription)
                    && !hasRelevantTool(originalTaskDescription, tools);

            if (response.skillMissing() || missingToolForExecutableTask) {
                if (synthesizer == null) {
                    return "Für diese Aufgabe fehlt mir aktuell noch ein passendes Werkzeug (JIT-Synthesizer ist nicht aktiviert).";
                }
                if (skillSynthesizedInCurrentRun) {
                    return "Ich habe bereits ein neues Werkzeug erstellt, aber die Aufgabe konnte damit dennoch nicht gelöst werden.";
                }

                String taskDescription = extractLatestUserPrompt(history);
                System.out.println("[JIT] Fehlendes Werkzeug erkannt. Generiere neuen Skill für: \"" + taskDescription + "\" ...");

                try {
                    Set<String> existingNames = tools.stream()
                            .map(ToolSchema::name)
                            .collect(Collectors.toSet());
                    SkillPlugin newSkill = synthesizer.createAndLoadMissingSkill(taskDescription, existingNames);
                    registry.register(newSkill);
                    skillSynthesizedInCurrentRun = true;

                    System.out.println("[JIT] Neues Werkzeug '" + newSkill.getName() + "' erfolgreich kompiliert und registriert!");

                    history.add(Message.user("SYSTEM-UPDATE: Das Werkzeug '" + newSkill.getName() + "' (" + newSkill.getDescription() + ") " + "ist jetzt verfügbar. Rufe dieses Werkzeug JETZT auf, um meine ursprüngliche Anfrage zu beantworten. " + "Antworte nicht mit [MISSING_SKILL]."));
                    continue;
                } catch (Exception e) {
                    return "Für diese Aufgabe fehlt mir ein passendes Werkzeug, und die automatische Erstellung ist fehlgeschlagen: " + e.getMessage();
                }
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

    private boolean isExecutableTask(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            return false;
        }
        if (EXECUTABLE_TASK_PATTERN.matcher(prompt).find()) {
            return true;
        }

        String normalized = prompt.toLowerCase(Locale.ROOT);
        boolean asksForCurrentValues = normalized.contains("aktuell")
                || normalized.contains("gerade")
                || normalized.contains("derzeit")
                || normalized.contains("schon")
                || normalized.contains("currently")
                || normalized.contains("right now");
        boolean mentionsJvm = normalized.contains("jvm") || normalized.contains("java virtual machine");
        boolean asksForRuntimeMetric = normalized.contains("uptime")
                || normalized.contains("heap")
                || normalized.contains("thread")
                || normalized.contains("laufzeit");
        return asksForCurrentValues && mentionsJvm && asksForRuntimeMetric;
    }

    private boolean hasRelevantTool(String prompt, List<ToolSchema> tools) {
        Set<String> taskTerms = tokenize(prompt).stream()
                .filter(term -> term.length() >= 3)
                .filter(term -> !GENERIC_TERMS.contains(term))
                .collect(Collectors.toSet());
        if (taskTerms.isEmpty()) {
            return false;
        }

        return tools.stream().anyMatch(tool -> {
            Set<String> toolTerms = tokenize(tool.name() + " " + tool.description());
            return taskTerms.stream().anyMatch(toolTerms::contains);
        });
    }

    private Set<String> tokenize(String text) {
        return java.util.Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                .collect(Collectors.toSet());
    }

    private String extractLatestUserPrompt(List<Message> history) {
        for (int i = history.size() - 1; i >= 0; i--) {
            Message msg = history.get(i);
            if (msg.role() == Message.Role.USER && msg.content() != null && !msg.content().isBlank()) {
                return msg.content();
            }
        }
        return "Unbekannte Aufgabe";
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
