package de.ju.skillcraft.jit;

import java.util.List;
import java.util.Objects;

public record ValidationResult(boolean valid, List<String> errors, List<String> warnings) {
    public ValidationResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    public static ValidationResult success() {
        return new ValidationResult(true, List.of(), List.of());
    }

    public static ValidationResult successWithWarnings(List<String> warnings) {
        return new ValidationResult(true, List.of(), Objects.requireNonNull(warnings));
    }

    public static ValidationResult failure(String error) {
        return new ValidationResult(false, List.of(Objects.requireNonNull(error)), List.of());
    }

    public static ValidationResult failure(List<String> errors) {
        Objects.requireNonNull(errors, "errors darf nicht null sein");
        if (errors.isEmpty()) {
            throw new IllegalArgumentException("Bei einem Fehlschlag muss mindestens ein Fehler angegeben werden.");
        }
        return new ValidationResult(false, errors, List.of());
    }

    public String formattedErrors() {
        return String.join("\n", errors);
    }
}