package de.ju.skillcraft.core;

import java.util.List;

public interface LLMClient {
    LLMResponse chat(List<Message> messages, List<ToolSchema> tools);
}