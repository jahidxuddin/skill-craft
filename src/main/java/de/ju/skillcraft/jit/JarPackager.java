package de.ju.skillcraft.jit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

public class JarPackager {
    private static final String SPI_SERVICE_PATH = "META-INF/services/de.ju.skillcraft.plugin.SkillPlugin";

    public void saveAsJar(Map<String, byte[]> bytecode, Path targetJar) {
        Objects.requireNonNull(bytecode, "bytecode darf nicht null sein");
        Objects.requireNonNull(targetJar, "targetJar darf nicht null sein");

        if (bytecode.isEmpty()) {
            throw new IllegalArgumentException("Bytecode-Map darf nicht leer sein.");
        }

        try {
            Path parentDir = targetJar.getParent();
            if (parentDir != null && Files.notExists(parentDir)) {
                Files.createDirectories(parentDir);
            }

            Manifest manifest = new Manifest();
            manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().putValue("Created-By", "SkillCraft JIT Packager");

            try (JarOutputStream jos = new JarOutputStream(Files.newOutputStream(targetJar), manifest)) {
                for (Map.Entry<String, byte[]> entry : bytecode.entrySet()) {
                    String className = entry.getKey();
                    byte[] classBytes = entry.getValue();

                    String entryPath = className.replace('.', '/') + ".class";
                    JarEntry jarEntry = new JarEntry(entryPath);
                    jos.putNextEntry(jarEntry);
                    jos.write(classBytes);
                    jos.closeEntry();
                }

                List<String> topLevelClasses = bytecode.keySet().stream().filter(name -> !name.contains("$")).toList();

                if (!topLevelClasses.isEmpty()) {
                    JarEntry spiEntry = new JarEntry(SPI_SERVICE_PATH);
                    jos.putNextEntry(spiEntry);
                    String spiContent = String.join("\n", topLevelClasses) + "\n";
                    jos.write(spiContent.getBytes(StandardCharsets.UTF_8));
                    jos.closeEntry();
                }
            }
        } catch (IOException e) {
            throw new RuntimeException("Fehler beim Erstellen der Plugin-JAR (" + targetJar + "): " + e.getMessage(), e);
        }
    }
}