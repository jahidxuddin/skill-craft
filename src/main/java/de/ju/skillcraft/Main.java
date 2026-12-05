package de.ju.skillcraft;

import de.ju.skillcraft.core.*;
import de.ju.skillcraft.plugin.SkillPlugin;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Scanner;

public class Main {
    private static final String banner = """
            ███████╗██╗  ██╗██╗██╗     ██╗      ██████╗██████╗  █████╗ ███████╗████████╗
            ██╔════╝██║ ██╔╝██║██║     ██║     ██╔════╝██╔══██╗██╔══██╗██╔════╝╚══██╔══╝
            ███████╗█████╔╝ ██║██║     ██║     ██║     ██████╔╝███████║█████╗     ██║  \s
            ╚════██║██╔═██╗ ██║██║     ██║     ██║     ██╔══██╗██╔══██║██╔══╝     ██║  \s
            ███████║██║  ██╗██║███████╗███████╗╚██████╗██║  ██║██║  ██║██║        ██║  \s
            ╚══════╝╚═╝  ╚═╝╚═╝╚══════╝╚══════╝ ╚═════╝╚═╝  ╚═╝╚═╝  ╚═╝╚═╝        ╚═╝  \s
            
            """;

    public static void main(String[] args) {
        PluginRegistry registry = new PluginRegistry(Path.of("plugins"));
        registry.loadAllFromDisk();

        registry.register(createSystemTimeSkill());

        LLMClient llmClient = new OpenAiCompatibleClient("http://localhost:11434/v1/chat/completions", "ollama", "qwen2.5-coder:14b");

        try (SandboxExecutor executor = new SandboxExecutor(10); Scanner scanner = new Scanner(System.in)) {

            AgentOrchestrator orchestrator = new AgentOrchestrator(llmClient, registry, executor, 5 // maxIterations pro Anfrage
            );

            System.out.println(banner);
            System.out.println("SkillCraft bereit! Gib deine Anfrage ein (oder 'exit' zum Beenden):");

            while (true) {
                System.out.print("\n>>> ");
                String input = scanner.nextLine();

                if (input == null || input.equalsIgnoreCase("exit")) {
                    break;
                }
                if (input.isBlank()) {
                    continue;
                }

                String answer = orchestrator.processUserPrompt(input);
                System.out.println(answer);
            }
        }
    }

    private static SkillPlugin createSystemTimeSkill() {
        return new SkillPlugin() {
            @Override
            public String getName() {
                return "get_current_time";
            }

            @Override
            public String getDescription() {
                return "Gibt das aktuelle Datum und die genaue Uhrzeit zurück.";
            }

            @Override
            public Map<String, Object> getParameterSchema() {
                return Map.of("type", "object", "properties", Map.of(), "required", new String[]{});
            }

            @Override
            public Map<String, Object> execute(Map<String, Object> args) {
                String now = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss"));
                return Map.of("current_datetime", now);
            }
        };
    }
}