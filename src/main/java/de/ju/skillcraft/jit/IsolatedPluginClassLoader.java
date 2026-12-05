package de.ju.skillcraft.jit;

import java.util.Map;
import java.util.Objects;

public class IsolatedPluginClassLoader extends ClassLoader {
    private final Map<String, byte[]> classBytecode;

    public IsolatedPluginClassLoader(Map<String, byte[]> classBytecode, ClassLoader parent) {
        super(Objects.requireNonNull(parent, "parent ClassLoader darf nicht null sein"));
        this.classBytecode = Map.copyOf(Objects.requireNonNull(classBytecode, "classBytecode darf nicht null sein"));
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        byte[] bytecode = classBytecode.get(name);
        if (bytecode == null) {
            throw new ClassNotFoundException("Klasse nicht im In-Memory-Bytecode gefunden: " + name);
        }
        return defineClass(name, bytecode, 0, bytecode.length);
    }
}