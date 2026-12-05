package de.ju.skillcraft;

import de.ju.skillcraft.core.*;
import de.ju.skillcraft.jit.*;

import java.nio.file.Path;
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
        Path pluginsDir = Path.of("plugins");
        PluginRegistry registry = new PluginRegistry(pluginsDir);
        registry.loadAllFromDisk();

        LLMClient llmClient = new OpenAiCompatibleClient("http://localhost:11434/v1/chat/completions", "ollama", "qwen2.5-coder:14b");

        AstSecurityValidator validator = new AstSecurityValidator();
        InMemoryCompiler compiler = new InMemoryCompiler();
        JarPackager packager = new JarPackager();
        SkillSynthesizer synthesizer = new SkillSynthesizer(llmClient, validator, compiler, packager, pluginsDir);

        try (SandboxExecutor executor = new SandboxExecutor(10); Scanner scanner = new Scanner(System.in)) {
            AgentOrchestrator orchestrator = new AgentOrchestrator(llmClient, registry, executor, synthesizer, 5);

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
}