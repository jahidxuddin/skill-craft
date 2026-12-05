package de.ju.skillcraft.core;

import java.util.List;
import java.util.Map;

public record LLMResponse(String content, List<ToolCall> toolCalls, boolean skillMissing) {
    public record ToolCall(String id, String toolName, Map<String, Object> arguments) {
    }

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }

    public boolean isFinalAnswer() {
        return !hasToolCalls() && !skillMissing && content != null && !content.isBlank();
    }
}