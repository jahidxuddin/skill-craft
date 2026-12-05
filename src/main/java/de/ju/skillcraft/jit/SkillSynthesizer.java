package de.ju.skillcraft.jit;

import de.ju.skillcraft.core.LLMClient;
import de.ju.skillcraft.core.LLMResponse;
import de.ju.skillcraft.core.Message;
import de.ju.skillcraft.plugin.SkillPlugin;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SkillSynthesizer {
    private static final Pattern PACKAGE_PATTERN = Pattern.compile("(?m)^\\s*package\\s+([\\w.]+)\\s*;");
    private static final Pattern CLASS_PATTERN = Pattern.compile("\\bpublic\\s+(?:final\\s+)?class\\s+([A-Za-z_][A-Za-z0-9_]*)\\b");

    private static final String SYSTEM_PROMPT = """
            Du bist ein Java-21-Plugin-Entwickler für das Framework SkillCraft.
            Deine einzige Aufgabe ist es, eine vollständige, kompilierbare Java-Klasse zu schreiben, die das Interface 'de.ju.skillcraft.plugin.SkillPlugin' implementiert.

            Strikte Regeln:
            1. Gib AUSSCHLIESSLICH reinen Java-Quellcode zurück. Keine Erklärungen, kein Markdown, keine ```java Code-Blöcke.
            2. Verwende das Package 'de.ju.skillcraft.plugins.generated'.
            3. Die Klasse muss 'public' sein, einen öffentlichen parameterlosen Konstruktor besitzen und 'SkillPlugin' implementieren.
            4. Implementiere exakt diese Methoden von SkillPlugin:
               - public String getName() (snake_case, eindeutig passend zur Aufgabe)
               - public String getDescription() (präzise Beschreibung auf Deutsch, wann das Tool genutzt wird)
               - public java.util.Map<String, Object> getParameterSchema()
                 WICHTIG: "required" MUSS zwingend eine java.util.List<String> sein (z. B. java.util.List.of("param1") oder java.util.List.of()), NIEMALS Map.of()!
                 Beispiel:
                 return java.util.Map.of(
                     "type", "object",
                     "properties", java.util.Map.of("numbers", java.util.Map.of("type", "array", "description", "Liste von Zahlen")),
                     "required", java.util.List.of("numbers")
                 );
               - public java.util.Map<String, Object> execute(java.util.Map<String, Object> args)
            5. Nutze ausschließlich Standard-Java-21-APIs (java.* / javax.*). Vermeide unsichere Operationen wie System.exit, Runtime.exec, ProcessBuilder, Dateisystem-Zugriffe (java.io / java.nio.file) oder Reflection.
            6. WICHTIG - Wiederverwendbarkeit: Erstelle ein ALLGEMEINES, parametrisiertes Werkzeug (z. B. 'calculate_statistics' für beliebige Zahlenlisten), NIEMALS ein Werkzeug für spezifische Einzelwerte aus der Anfrage. Die Beschreibung (getDescription) muss allgemein formuliert sein.
            7. Wandle Zahlen aus args in execute(...) immer über '((Number) item).doubleValue()' um.
            """;

    private final LLMClient architectLLM;
    private final AstSecurityValidator validator;
    private final InMemoryCompiler compiler;
    private final JarPackager packager;
    private final Path pluginsDirectory;
    private final int maxAttempts;

    public SkillSynthesizer(LLMClient architectLLM, AstSecurityValidator validator, InMemoryCompiler compiler, JarPackager packager) {
        this(architectLLM, validator, compiler, packager, Path.of("plugins"));
    }

    public SkillSynthesizer(LLMClient architectLLM, AstSecurityValidator validator, InMemoryCompiler compiler, JarPackager packager, Path pluginsDirectory) {
        this.architectLLM = Objects.requireNonNull(architectLLM, "architectLLM darf nicht null sein");
        this.validator = Objects.requireNonNull(validator, "validator darf nicht null sein");
        this.compiler = Objects.requireNonNull(compiler, "compiler darf nicht null sein");
        this.packager = Objects.requireNonNull(packager, "packager darf nicht null sein");
        this.pluginsDirectory = Objects.requireNonNull(pluginsDirectory, "pluginsDirectory darf nicht null sein");
        this.maxAttempts = 3;
    }

    public SkillPlugin createAndLoadMissingSkill(String taskDescription) {
        return createAndLoadMissingSkill(taskDescription, Set.of());
    }

    public SkillPlugin createAndLoadMissingSkill(String taskDescription, Set<String> existingToolNames) {
        if (taskDescription == null || taskDescription.isBlank()) {
            throw new IllegalArgumentException("taskDescription darf nicht leer sein.");
        }
        Objects.requireNonNull(existingToolNames, "existingToolNames darf nicht null sein");

        List<Message> messages = new ArrayList<>();
        messages.add(Message.system(SYSTEM_PROMPT));
        String existingInfo = existingToolNames.isEmpty()
                ? ""
                : "\n\nWICHTIG: Folgende Werkzeug-Namen existieren BEREITS und dürfen NICHT erneut verwendet werden (wähle einen neuen, spezifischeren Namen für getName() und die Java-Klasse): "
                        + String.join(", ", new TreeSet<>(existingToolNames));
        messages.add(Message.user("Erstelle ein neues SkillPlugin für folgende Aufgabe:\n" + taskDescription + existingInfo));

        String lastFailureReason = "Unbekannter Fehler";

        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            LLMResponse response = architectLLM.chat(messages, List.of());
            String rawContent = response.content();

            if (rawContent == null || rawContent.isBlank()) {
                lastFailureReason = "LLM hat eine leere Antwort geliefert.";
                messages.add(Message.user("Deine letzte Antwort war leer. Gib bitte den vollständigen Java-Quellcode zurück."));
                continue;
            }

            String sourceCode = stripMarkdownFences(rawContent);
            String fullClassName;

            try {
                fullClassName = extractFullClassName(sourceCode);
            } catch (IllegalStateException e) {
                lastFailureReason = e.getMessage();
                messages.add(Message.assistant(rawContent));
                messages.add(Message.user("Fehler in der Klassenstruktur: " + lastFailureReason + " Korrigiere den Code."));
                continue;
            }

            ValidationResult securityResult = validator.validateSourceCode(sourceCode);
            if (!securityResult.valid()) {
                lastFailureReason = "Security-Verstoß:\n" + securityResult.formattedErrors();
                messages.add(Message.assistant(rawContent));
                messages.add(Message.user("Der generierte Code verstößt gegen Sicherheitsrichtlinien:\n" + securityResult.formattedErrors() + "\nBehebe diese Verstöße und gib den kompletten korrigierten Java-Code zurück."));
                continue;
            }

            CompilationResult compilationResult = compiler.compile(fullClassName, sourceCode);
            if (!compilationResult.success()) {
                lastFailureReason = "Compiler-Fehler:\n" + compilationResult.formattedErrors();
                messages.add(Message.assistant(rawContent));
                messages.add(Message.user("Der Java-Code konnte nicht kompiliert werden:\n" + compilationResult.formattedErrors() + "\nBehebe alle Compiler-Fehler und gib den kompletten korrigierten Java-Code zurück."));
                continue;
            }

            try {
                Map<String, byte[]> bytecode = compilationResult.compiledClasses();
                SkillPlugin candidate;
                try {
                    candidate = instantiateInMemory(bytecode, fullClassName);
                    validateParameterSchema(candidate.getParameterSchema());
                } catch (IllegalArgumentException e) {
                    lastFailureReason = e.getMessage();
                    messages.add(Message.assistant(rawContent));
                    messages.add(Message.user("Der generierte Skill hat ein ungültiges Parameter-Schema: " + lastFailureReason + " Korrigiere das Schema und gib den vollständigen Java-Quellcode erneut zurück."));
                    continue;
                }

                Path targetJar = pluginsDirectory.resolve(fullClassName + ".jar");
                packager.saveAsJar(bytecode, targetJar);
                return candidate;
            } catch (Exception e) {
                throw new RuntimeException("Kompilierter Skill konnte nicht verpackt oder geladen werden: " + e.getMessage(), e);
            }
        }

        throw new RuntimeException("Skill-Generierung nach " + maxAttempts + " Versuchen fehlgeschlagen. Letzter Fehler:\n" + lastFailureReason);
    }

    private void validateParameterSchema(Map<String, Object> schema) {
        if (schema == null) {
            throw new IllegalArgumentException("getParameterSchema() darf nicht null zurückgeben.");
        }
        Object required = schema.get("required");
        if (required != null && !(required instanceof List<?>) && !(required instanceof String[])) {
            throw new IllegalArgumentException(
                    "Schema-Fehler: 'required' muss eine List<String> oder String[] sein (z. B. List.of(\"numbers\")), war aber: "
                            + required.getClass().getSimpleName()
            );
        }
        Object properties = schema.get("properties");
        if (properties != null && !(properties instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("Schema-Fehler: 'properties' muss eine Map<String, Object> sein.");
        }
    }

    private String stripMarkdownFences(String raw) {
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline != -1) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            int lastFence = trimmed.lastIndexOf("```");
            if (lastFence != -1) {
                trimmed = trimmed.substring(0, lastFence);
            }
        }
        return trimmed.trim();
    }

    private String extractFullClassName(String sourceCode) {
        Matcher classMatcher = CLASS_PATTERN.matcher(sourceCode);
        if (!classMatcher.find()) {
            throw new IllegalStateException("Keine 'public class ...'-Deklaration im generierten Code gefunden.");
        }
        String simpleClassName = classMatcher.group(1);

        Matcher pkgMatcher = PACKAGE_PATTERN.matcher(sourceCode);
        if (pkgMatcher.find()) {
            return pkgMatcher.group(1) + "." + simpleClassName;
        }
        return simpleClassName;
    }

    private SkillPlugin instantiateInMemory(Map<String, byte[]> bytecode, String fullClassName) throws Exception {
        IsolatedPluginClassLoader loader = new IsolatedPluginClassLoader(bytecode, SkillPlugin.class.getClassLoader());
        Class<?> clazz = loader.loadClass(fullClassName);

        if (!SkillPlugin.class.isAssignableFrom(clazz)) {
            throw new IllegalStateException("Generierte Klasse " + fullClassName + " implementiert nicht SkillPlugin.");
        }

        return (SkillPlugin) clazz.getDeclaredConstructor().newInstance();
    }
}
