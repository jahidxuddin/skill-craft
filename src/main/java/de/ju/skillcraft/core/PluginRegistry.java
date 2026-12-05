package de.ju.skillcraft.core;

import de.ju.skillcraft.plugin.SkillPlugin;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

public class PluginRegistry {
    private final Map<String, SkillPlugin> activePlugins = new ConcurrentHashMap<>();
    private final Path pluginsDirectory;

    public PluginRegistry(Path pluginsDirectory) {
        this.pluginsDirectory = Objects.requireNonNull(pluginsDirectory, "pluginsDirectory darf nicht null sein");
    }

    public void loadAllFromDisk() {
        try {
            if (Files.notExists(pluginsDirectory)) {
                Files.createDirectories(pluginsDirectory);
                return;
            }

            try (Stream<Path> files = Files.list(pluginsDirectory)) {
                files.filter(path -> path.toString().endsWith(".jar")).forEach(this::loadJarPlugin);
            }
        } catch (IOException e) {
            throw new RuntimeException("Fehler beim Lesen des Plugin-Verzeichnisses: " + pluginsDirectory, e);
        }
    }

    private void loadJarPlugin(Path jarPath) {
        try {
            URL jarUrl = jarPath.toUri().toURL();
            URLClassLoader pluginClassLoader = new URLClassLoader(new URL[]{jarUrl}, this.getClass().getClassLoader());

            ServiceLoader<SkillPlugin> loader = ServiceLoader.load(SkillPlugin.class, pluginClassLoader);
            for (SkillPlugin plugin : loader) {
                register(plugin);
            }
        } catch (Exception e) {
            System.err.println("Warnung: Konnte Plugin-JAR nicht laden (" + jarPath.getFileName() + "): " + e.getMessage());
        }
    }

    public void register(SkillPlugin plugin) {
        Objects.requireNonNull(plugin, "Plugin darf nicht null sein");
        if (plugin.getName() == null || plugin.getName().isBlank()) {
            throw new IllegalArgumentException("Plugin-Name darf nicht leer sein.");
        }
        activePlugins.put(plugin.getName(), plugin);
    }

    public Optional<SkillPlugin> getPlugin(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(activePlugins.get(name));
    }

    public List<ToolSchema> exportAllAsToolSchema() {
        return activePlugins.values().stream().map(plugin -> new ToolSchema(plugin.getName(), plugin.getDescription(), plugin.getParameterSchema())).toList();
    }
}