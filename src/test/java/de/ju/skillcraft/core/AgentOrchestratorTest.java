package de.ju.skillcraft.core;

import de.ju.skillcraft.jit.AstSecurityValidator;
import de.ju.skillcraft.jit.InMemoryCompiler;
import de.ju.skillcraft.jit.JarPackager;
import de.ju.skillcraft.jit.SkillSynthesizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentOrchestratorTest {
    @TempDir
    Path tempDir;

    @Test
    void createsSkillsForExecutableRequestsWhenLlmAnswersDirectly() {
        assertSkillGeneratedForDirectAnswer(
                "Berechne den HMAC-SHA256-Hex-Wert für die Nachricht 'Bestellung-98412' als Skill.",
                "HmacSkillPlugin",
                "calculate_hmac"
        );
        assertSkillGeneratedForDirectAnswer(
                "Wie lange läuft meine JVM schon, wie viele Threads sind aktuell aktiv und wie viel Heap ist gerade belegt?",
                "JvmMetricsSkillPlugin",
                "inspect_jvm_metrics"
        );
    }

    @Test
    void doesNotCreateASkillForAGreeting() throws Exception {
        AtomicInteger synthesisCalls = new AtomicInteger();
        LLMClient agentClient = (messages, tools) -> new LLMResponse("Hallo! Wie kann ich Ihnen helfen?", List.of(), false);
        LLMClient architectClient = (messages, tools) -> {
            synthesisCalls.incrementAndGet();
            return new LLMResponse(pluginSource("UnusedPlugin", "unused_tool"), List.of(), false);
        };
        Path pluginsDirectory = tempDir.resolve("greeting-plugins");
        PluginRegistry registry = new PluginRegistry(pluginsDirectory);
        registry.loadAllFromDisk();
        SkillSynthesizer synthesizer = synthesizer(architectClient, pluginsDirectory);

        try (SandboxExecutor executor = new SandboxExecutor(5)) {
            AgentOrchestrator orchestrator = new AgentOrchestrator(agentClient, registry, executor, synthesizer, 5);
            assertEquals("Hallo! Wie kann ich Ihnen helfen?", orchestrator.processUserPrompt("Hallo"));
        }

        assertEquals(0, synthesisCalls.get());
        assertFalse(Files.exists(pluginsDirectory.resolve("de.ju.skillcraft.plugins.generated.UnusedPlugin.jar")));
    }

    private void assertSkillGeneratedForDirectAnswer(String prompt, String className, String toolName) {
        AtomicInteger agentCalls = new AtomicInteger();
        AtomicInteger synthesisCalls = new AtomicInteger();
        List<List<ToolSchema>> offeredTools = new ArrayList<>();
        LLMClient agentClient = (messages, tools) -> {
            offeredTools.add(List.copyOf(tools));
            agentCalls.incrementAndGet();
            return new LLMResponse("Ich kann das direkt beantworten.", List.of(), false);
        };
        LLMClient architectClient = (messages, tools) -> {
            synthesisCalls.incrementAndGet();
            return new LLMResponse(pluginSource(className, toolName), List.of(), false);
        };

        Path pluginsDirectory = tempDir.resolve(toolName);
        PluginRegistry registry = new PluginRegistry(pluginsDirectory);
        registry.loadAllFromDisk();
        SkillSynthesizer synthesizer = synthesizer(architectClient, pluginsDirectory);

        try (SandboxExecutor executor = new SandboxExecutor(5)) {
            AgentOrchestrator orchestrator = new AgentOrchestrator(agentClient, registry, executor, synthesizer, 5);
            assertEquals("Ich kann das direkt beantworten.", orchestrator.processUserPrompt(prompt));
        }

        assertEquals(1, synthesisCalls.get());
        assertEquals(2, agentCalls.get());
        assertTrue(offeredTools.get(1).stream().anyMatch(tool -> tool.name().equals(toolName)));
        assertTrue(Files.exists(pluginsDirectory.resolve("de.ju.skillcraft.plugins.generated." + className + ".jar")));
    }

    private SkillSynthesizer synthesizer(LLMClient architectClient, Path pluginsDirectory) {
        return new SkillSynthesizer(
                architectClient,
                new AstSecurityValidator(),
                new InMemoryCompiler(),
                new JarPackager(),
                pluginsDirectory
        );
    }

    private static String pluginSource(String className, String toolName) {
        return """
                package de.ju.skillcraft.plugins.generated;

                public class %s implements de.ju.skillcraft.plugin.SkillPlugin {
                    public %s() {}
                    public String getName() { return "%s"; }
                    public String getDescription() { return "Testwerkzeug für die angeforderte Aufgabe"; }
                    public java.util.Map<String, Object> getParameterSchema() {
                        return java.util.Map.of("type", "object", "properties", java.util.Map.of(), "required", java.util.List.of());
                    }
                    public java.util.Map<String, Object> execute(java.util.Map<String, Object> args) {
                        return java.util.Map.of("result", "ok");
                    }
                }
                """.formatted(className, className, toolName);
    }
}
