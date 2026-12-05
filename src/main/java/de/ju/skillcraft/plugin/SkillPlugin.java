package de.ju.skillcraft.plugin;

import java.util.Map;

public interface SkillPlugin {
    String getName();

    String getDescription();

    Map<String, Object> getParameterSchema();

    Map<String, Object> execute(Map<String, Object> args);
}