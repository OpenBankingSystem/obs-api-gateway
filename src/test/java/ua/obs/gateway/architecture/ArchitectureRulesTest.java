package ua.obs.gateway.architecture;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.Trees;
import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.JavaCompiler;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import ua.obs.gateway.GatewayApplication;

/** Build-time checks for dependency direction and the project's explicit type convention. */
class ArchitectureRulesTest {
    @Test
    void keepsLayerDependenciesPointingInward() throws Exception {
        Path classes = Path.of(GatewayApplication.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        java.util.spi.ToolProvider dependencyTool = java.util.spi.ToolProvider.findFirst("jdeps").orElseThrow();
        StringWriter output = new StringWriter();
        StringWriter errors = new StringWriter();
        int exitCode;
        try (PrintWriter standardOutput = new PrintWriter(output); PrintWriter standardError = new PrintWriter(errors)) {
            exitCode = dependencyTool.run(standardOutput, standardError, "--ignore-missing-deps", "-verbose:class",
                    "-filter:none", "--class-path", classes.toString(), classes.toString());
        }
        assertThat(exitCode).as(errors.toString()).isZero();
        Pattern dependencies = Pattern.compile("(?m)^\\s+(ua\\.obs\\.gateway\\.(domain|application|web)\\.\\S+)\\s+->\\s+(\\S+)");
        Matcher dependency = dependencies.matcher(output.toString());
        List<String> violations = new ArrayList<>();
        int inspected = 0;
        while (dependency.find()) {
            inspected++;
            String owner = dependency.group(1);
            String layer = dependency.group(2);
            String target = dependency.group(3);
            boolean allowed = layer.equals("web")
                    ? !target.startsWith("ua.obs.gateway.infrastructure.") && !target.equals(GatewayApplication.class.getName())
                    : target.startsWith("java.") || target.startsWith("ua.obs.gateway.domain.")
                            || (layer.equals("application") && target.startsWith("ua.obs.gateway.application."));
            if (!allowed) {
                violations.add(owner + " -> " + target);
            }
        }
        assertThat(inspected).as("Layer bytecode dependencies were inspected").isPositive();
        assertThat(violations).as("Core must be framework independent; web must not depend on infrastructure").isEmpty();
    }

    @Test
    void requiresExplicitLocalTypesInProductionAndTestSources() throws Exception {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler).as("Architecture checks require the JDK used to build this project").isNotNull();
        List<File> sourceFiles;
        try (Stream<Path> paths = Files.walk(Path.of("src"))) {
            sourceFiles = paths.filter(path -> path.toString().endsWith(".java"))
                    .sorted().map(Path::toFile).toList();
        }
        assertThat(sourceFiles).isNotEmpty();
        List<String> violations = new ArrayList<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(null, Locale.ROOT, StandardCharsets.UTF_8)) {
            JavacTask parser = (JavacTask) compiler.getTask(null, fileManager, null, List.of("-proc:none"), null,
                    fileManager.getJavaFileObjectsFromFiles(sourceFiles));
            Trees trees = Trees.instance(parser);
            for (CompilationUnitTree source : parser.parse()) {
                new TreePathScanner<Void, Void>() {
                    @Override
                    public Void visitVariable(VariableTree variable, Void unused) {
                        Tree parent = getCurrentPath().getParentPath().getLeaf();
                        if (variable.getType() == null && parent.getKind() != Tree.Kind.LAMBDA_EXPRESSION) {
                            long position = trees.getSourcePositions().getStartPosition(source, variable);
                            long line = source.getLineMap().getLineNumber(position);
                            violations.add(source.getSourceFile().getName() + ":" + line + " " + variable.getName());
                        }
                        return super.visitVariable(variable, unused);
                    }
                }.scan(source, null);
            }
        }
        assertThat(violations).as("Local declarations must use explicit types").isEmpty();
    }
}
