package de.ju.skillcraft.core;

import java.util.Map;

public record ToolSchema(String name, String description, Map<String, Object> parameters) {
}