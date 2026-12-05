package de.ju.skillcraft.jit;

import java.util.List;
import java.util.Map;
import java.util.Objects;

public record CompilationResult(boolean success, Map<String, byte[]> compiledClasses, List<String> errors) {
    public CompilationResult {
        compiledClasses = compiledClasses == null ? Map.of() : Map.copyOf(compiledClasses);
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public static CompilationResult success(Map<String, byte[]> compiledClasses) {
        Objects.requireNonNull(compiledClasses, "compiledClasses darf nicht null sein");
        if (compiledClasses.isEmpty()) {
            throw new IllegalArgumentException("Bei erfolgreicher Kompilierung muss mindestens eine Klasse vorliegen.");
        }
        return new CompilationResult(true, compiledClasses, List.of());
    }

    public static CompilationResult failure(String error) {
        return new CompilationResult(false, Map.of(), List.of(Objects.requireNonNull(error)));
    }

    public static CompilationResult failure(List<String> errors) {
        Objects.requireNonNull(errors, "errors darf nicht null sein");
        if (errors.isEmpty()) {
            throw new IllegalArgumentException("Bei einem Fehlschlag muss mindestens ein Fehler angegeben werden.");
        }
        return new CompilationResult(false, Map.of(), errors);
    }

    public String formattedErrors() {
        return String.join("\n", errors);
    }
}