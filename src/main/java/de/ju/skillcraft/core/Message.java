package de.ju.skillcraft.core;

import java.util.List;

public record Message(Role role, String content, String toolCallId, List<LLMResponse.ToolCall> toolCalls) {
    public enum Role {
        SYSTEM, USER, ASSISTANT, TOOL
    }

    public static Message system(String content) {
        return new Message(Role.SYSTEM, content, null, List.of());
    }

    public static Message user(String content) {
        return new Message(Role.USER, content, null, List.of());
    }

    public static Message assistant(String content) {
        return new Message(Role.ASSISTANT, content, null, List.of());
    }

    public static Message assistantToolCalls(String content, List<LLMResponse.ToolCall> toolCalls) {
        return new Message(Role.ASSISTANT, content, null, List.copyOf(toolCalls));
    }

    public static Message toolResult(String toolCallId, String jsonResult) {
        return new Message(Role.TOOL, jsonResult, toolCallId, List.of());
    }
}