package de.ju.skillcraft.jit;

import de.ju.skillcraft.core.LLMClient;
import de.ju.skillcraft.core.LLMResponse;
import de.ju.skillcraft.core.Message;
import de.ju.skillcraft.plugin.SkillPlugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillSynthesizerTest {
    @TempDir
    Path tempDir;

    @Test
    void repairsInvalidRequiredSchemaBeforeSavingPlugin() {
        List<List<Message>> requests = new ArrayList<>();
        List<String> generatedSources = List.of(
                pluginSource("java.util.Map.of(\"numbers\", \"numbers\")"),
                pluginSource("java.util.List.of(\"numbers\")")
        );
        LLMClient fakeLlm = (messages, tools) -> {
            requests.add(List.copyOf(messages));
            String source = generatedSources.get(requests.size() - 1);
            return new LLMResponse(source, List.of(), false);
        };

        SkillSynthesizer synthesizer = new SkillSynthesizer(
                fakeLlm,
                new AstSecurityValidator(),
                new InMemoryCompiler(),
                new JarPackager(),
                tempDir
        );

        SkillPlugin plugin = synthesizer.createAndLoadMissingSkill("Berechne eine Summe.");

        assertEquals(2, requests.size(), "Das ungültige Schema muss eine Korrekturrunde auslösen.");
        assertTrue(requests.get(1).stream().anyMatch(message ->
                message.role() == Message.Role.USER
                        && message.content().contains("'required' muss eine List<String> oder String[] sein")));
        assertInstanceOf(List.class, plugin.getParameterSchema().get("required"));
        assertTrue(Files.exists(tempDir.resolve("de.ju.skillcraft.plugins.generated.RetryPlugin.jar")));
    }

    private static String pluginSource(String requiredExpression) {
        return """
                package de.ju.skillcraft.plugins.generated;

                public class RetryPlugin implements de.ju.skillcraft.plugin.SkillPlugin {
                    public RetryPlugin() {}
                    public String getName() { return "retry_test"; }
                    public String getDescription() { return "Testwerkzeug"; }
                    public java.util.Map<String, Object> getParameterSchema() {
                        return java.util.Map.of(
                                "type", "object",
                                "properties", java.util.Map.of("numbers", java.util.Map.of("type", "array")),
                                "required", %s
                        );
                    }
                    public java.util.Map<String, Object> execute(java.util.Map<String, Object> args) {
                        return java.util.Map.of("result", "ok");
                    }
                }
                """.formatted(requiredExpression);
    }
}
