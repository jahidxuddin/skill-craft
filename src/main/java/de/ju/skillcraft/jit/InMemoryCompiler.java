package de.ju.skillcraft.jit;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class InMemoryCompiler {
    private final JavaCompiler javac;

    public InMemoryCompiler() {
        this.javac = ToolProvider.getSystemJavaCompiler();
        if (this.javac == null) {
            throw new IllegalStateException("Kein JavaCompiler verfügbar. Bitte stelle sicher, dass ein JDK (nicht nur eine JRE) verwendet wird.");
        }
    }

    public CompilationResult compile(String className, String sourceCode) {
        Objects.requireNonNull(className, "className darf nicht null sein");
        Objects.requireNonNull(sourceCode, "sourceCode darf nicht null sein");

        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        StandardJavaFileManager standardFileManager = javac.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8);

        InMemoryFileManager memoryFileManager = new InMemoryFileManager(standardFileManager);
        JavaFileObject sourceFile = new StringSourceFileObject(className, sourceCode);

        String classpath = System.getProperty("java.class.path");
        List<String> compilerOptions = List.of("-classpath", classpath, "--release", "21");

        JavaCompiler.CompilationTask task = javac.getTask(null, memoryFileManager, diagnostics, compilerOptions, null, List.of(sourceFile));

        boolean success = Boolean.TRUE.equals(task.call());

        if (!success) {
            List<String> errors = new ArrayList<>();
            for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    errors.add(String.format("Zeile %d: %s", diagnostic.getLineNumber(), diagnostic.getMessage(null)));
                }
            }
            if (errors.isEmpty()) {
                errors.add("Unbekannter Compiler-Fehler beim Kompilieren von " + className);
            }
            return CompilationResult.failure(errors);
        }

        return CompilationResult.success(memoryFileManager.getCompiledClasses());
    }

    private static final class StringSourceFileObject extends SimpleJavaFileObject {
        private final String sourceCode;

        StringSourceFileObject(String className, String sourceCode) {
            super(URI.create("string:///" + className.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
            this.sourceCode = sourceCode;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return sourceCode;
        }
    }

    private static final class ByteArrayClassFileObject extends SimpleJavaFileObject {
        private final ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

        ByteArrayClassFileObject(String className, Kind kind) {
            super(URI.create("bytes:///" + className.replace('.', '/') + kind.extension), kind);
        }

        @Override
        public OutputStream openOutputStream() {
            return outputStream;
        }

        byte[] getBytes() {
            return outputStream.toByteArray();
        }
    }

    private static final class InMemoryFileManager extends ForwardingJavaFileManager<StandardJavaFileManager> {
        private final Map<String, ByteArrayClassFileObject> compiledOutputs = new LinkedHashMap<>();

        InMemoryFileManager(StandardJavaFileManager fileManager) {
            super(fileManager);
        }

        @Override
        public JavaFileObject getJavaFileForOutput(Location location, String className, JavaFileObject.Kind kind, FileObject sibling) throws IOException {
            if (kind == JavaFileObject.Kind.CLASS) {
                ByteArrayClassFileObject classFileObject = new ByteArrayClassFileObject(className, kind);
                compiledOutputs.put(className, classFileObject);
                return classFileObject;
            }
            return super.getJavaFileForOutput(location, className, kind, sibling);
        }

        Map<String, byte[]> getCompiledClasses() {
            Map<String, byte[]> result = new LinkedHashMap<>();
            for (Map.Entry<String, ByteArrayClassFileObject> entry : compiledOutputs.entrySet()) {
                result.put(entry.getKey(), entry.getValue().getBytes());
            }
            return result;
        }
    }
}