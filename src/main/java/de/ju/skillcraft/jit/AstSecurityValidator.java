package de.ju.skillcraft.jit;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;

import javax.tools.JavaCompiler;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public class AstSecurityValidator {

    private static final Set<String> DEFAULT_FORBIDDEN_PACKAGES = Set.of("java.lang.reflect", "java.lang.invoke", "java.io", "java.nio.file", "java.net", "java.rmi", "java.sql", "javax.naming", "javax.script", "sun.misc", "jdk.internal");

    private static final Set<String> FORBIDDEN_TYPES = Set.of("ProcessBuilder", "Runtime", "System", "ClassLoader", "URLClassLoader", "Thread", "MethodHandles");

    private static final Set<String> FORBIDDEN_METHODS = Set.of("exit", "halt", "load", "loadLibrary", "forName", "getDeclaredField", "getDeclaredMethod", "setAccessible", "exec");

    private final Set<String> forbiddenPackages;
    private final JavaCompiler javac;

    public AstSecurityValidator() {
        this(DEFAULT_FORBIDDEN_PACKAGES);
    }

    public AstSecurityValidator(Set<String> forbiddenPackages) {
        this.forbiddenPackages = Set.copyOf(Objects.requireNonNull(forbiddenPackages, "forbiddenPackages darf nicht null sein"));
        this.javac = ToolProvider.getSystemJavaCompiler();
        if (this.javac == null) {
            throw new IllegalStateException("Kein JavaCompiler verfügbar. Bitte stelle sicher, dass ein JDK verwendet wird.");
        }
    }

    public ValidationResult validateSourceCode(String sourceCode) {
        if (sourceCode == null || sourceCode.isBlank()) {
            return ValidationResult.failure("Quellcode darf nicht leer sein.");
        }

        List<String> violations = new ArrayList<>();

        try {
            SimpleJavaFileObject fileObject = new SimpleJavaFileObject(URI.create("string:///ValidationTarget.java"), javax.tools.JavaFileObject.Kind.SOURCE) {
                @Override
                public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                    return sourceCode;
                }
            };

            JavacTask task = (JavacTask) javac.getTask(null, null, diagnostic -> {
                if (diagnostic.getKind() == javax.tools.Diagnostic.Kind.ERROR) {
                    violations.add("Syntaxfehler in Zeile " + diagnostic.getLineNumber() + ": " + diagnostic.getMessage(null));
                }
            }, List.of("--release", "21"), null, List.of(fileObject));

            Iterable<? extends CompilationUnitTree> astTrees = task.parse();
            if (!violations.isEmpty()) {
                return ValidationResult.failure(violations);
            }

            SecurityAstScanner scanner = new SecurityAstScanner(violations);
            for (CompilationUnitTree tree : astTrees) {
                scanner.scan(tree, null);
            }

        } catch (Exception e) {
            return ValidationResult.failure("Fehler bei der AST-Sicherheitsanalyse: " + e.getMessage());
        }

        return violations.isEmpty() ? ValidationResult.success() : ValidationResult.failure(violations);
    }

    private boolean isForbiddenPackage(String qualifiedName) {
        for (String forbidden : forbiddenPackages) {
            if (qualifiedName.equals(forbidden) || qualifiedName.startsWith(forbidden + ".")) {
                return true;
            }
        }
        return false;
    }

    private final class SecurityAstScanner extends TreeScanner<Void, Void> {
        private final List<String> violations;

        private SecurityAstScanner(List<String> violations) {
            this.violations = violations;
        }

        @Override
        public Void visitImport(ImportTree node, Void unused) {
            String importName = node.getQualifiedIdentifier().toString();
            if (isForbiddenPackage(importName)) {
                violations.add("Verbotener Import erkannt: '" + importName + "'");
            }
            return super.visitImport(node, unused);
        }

        @Override
        public Void visitMemberSelect(MemberSelectTree node, Void unused) {
            String fullExpression = node.toString();
            if (isForbiddenPackage(fullExpression)) {
                violations.add("Verbotener Paketzugriff erkannt: '" + fullExpression + "'");
            }
            return super.visitMemberSelect(node, unused);
        }

        @Override
        public Void visitIdentifier(IdentifierTree node, Void unused) {
            String name = node.getName().toString();
            if (FORBIDDEN_TYPES.contains(name)) {
                violations.add("Verbotene Klasse/Typ verwendet: '" + name + "'");
            }
            return super.visitIdentifier(node, unused);
        }

        @Override
        public Void visitNewClass(NewClassTree node, Void unused) {
            String className = node.getIdentifier().toString();
            if (FORBIDDEN_TYPES.contains(className) || isForbiddenPackage(className)) {
                violations.add("Verbotene Objekt-Instanziierung: 'new " + className + "(...)'");
            }
            return super.visitNewClass(node, unused);
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
            String methodSelect = node.getMethodSelect().toString();
            String methodName = methodSelect.contains(".") ? methodSelect.substring(methodSelect.lastIndexOf('.') + 1) : methodSelect;

            if (FORBIDDEN_METHODS.contains(methodName)) {
                violations.add("Verbotener Methodenaufruf erkannt: '" + methodSelect + "(...)'");
            }
            return super.visitMethodInvocation(node, unused);
        }
    }
}