/*
 * Copyright 2026 the original author or authors.
 * <p>
 * Licensed under the Moderne Source Available License (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * <p>
 * https://docs.moderne.io/licensing/moderne-source-available-license
 * <p>
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.openrewrite.java.logging.log4j;

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.java.*;
import org.openrewrite.java.logging.log4j.table.UnmigratedLog4j1Configuration;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaSourceFile;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

@EqualsAndHashCode(callSuper = false)
@Value
public class MigrateLog4j1Configurators extends ScanningRecipe<Log4j1ConfigurationFiles> {

    private static final String PROPERTY_CONFIGURATOR = "org.apache.log4j.PropertyConfigurator";
    private static final String DOM_CONFIGURATOR = "org.apache.log4j.xml.DOMConfigurator";
    private static final String BASIC_CONFIGURATOR = "org.apache.log4j.BasicConfigurator";

    /**
     * Calls that load a configuration file, by path or by URL.
     */
    private static final MethodMatcher[] LOAD_FILE = {
            new MethodMatcher(PROPERTY_CONFIGURATOR + " configure(String)"),
            new MethodMatcher(PROPERTY_CONFIGURATOR + " configure(java.net.URL)"),
            new MethodMatcher(PROPERTY_CONFIGURATOR + " configureAndWatch(String, ..)"),
            new MethodMatcher(DOM_CONFIGURATOR + " configure(String)"),
            new MethodMatcher(DOM_CONFIGURATOR + " configure(java.net.URL)"),
            new MethodMatcher(DOM_CONFIGURATOR + " configureAndWatch(String, ..)")
    };

    private static final MethodMatcher[] DO_CONFIGURE = {
            new MethodMatcher(PROPERTY_CONFIGURATOR + " doConfigure(String, org.apache.log4j.spi.LoggerRepository)"),
            new MethodMatcher(PROPERTY_CONFIGURATOR + " doConfigure(java.net.URL, org.apache.log4j.spi.LoggerRepository)"),
            new MethodMatcher(DOM_CONFIGURATOR + " doConfigure(String, org.apache.log4j.spi.LoggerRepository)"),
            new MethodMatcher(DOM_CONFIGURATOR + " doConfigure(java.net.URL, org.apache.log4j.spi.LoggerRepository)")
    };

    private static final MethodMatcher GET_LOGGER_REPOSITORY =
            new MethodMatcher("org.apache.log4j.LogManager getLoggerRepository()");

    private static final MethodMatcher SYSTEM_PROPERTY = new MethodMatcher("java.lang.System getProperty(String, String)");

    private static final MethodMatcher BASIC_CONFIGURE = new MethodMatcher(BASIC_CONFIGURATOR + " configure()");

    /**
     * Calls with no Log4j 2 counterpart that a recipe could write, reported in the data table.
     */
    private static final MethodMatcher[] UNSUPPORTED = {
            new MethodMatcher(PROPERTY_CONFIGURATOR + " configure(java.util.Properties)"),
            new MethodMatcher(PROPERTY_CONFIGURATOR + " configure(java.io.InputStream)"),
            new MethodMatcher(PROPERTY_CONFIGURATOR + " doConfigure(..)"),
            new MethodMatcher(DOM_CONFIGURATOR + " configure(org.w3c.dom.Element)"),
            new MethodMatcher(DOM_CONFIGURATOR + " doConfigure(..)"),
            new MethodMatcher(BASIC_CONFIGURATOR + " configure(org.apache.log4j.Appender)"),
            new MethodMatcher(BASIC_CONFIGURATOR + " resetConfiguration()")
    };

    transient UnmigratedLog4j1Configuration unmigrated = new UnmigratedLog4j1Configuration(this);

    String displayName = "Migrate Log4j 1.x configurator calls to Log4j 2.x `Configurator`";

    String description = "Replaces the calls of Log4j 1.x's `PropertyConfigurator` and `DOMConfigurator` that load a " +
                         "configuration file with `Configurator.reconfigure` of Log4j 2.x Core, and points them at the file " +
                         "that `MigrateLog4j1ConfigurationFiles` converts, such as `log4j2.properties` for `log4j.properties`. " +
                         "A call is only changed when its path names a Log4j 1.x configuration file of the repository that is " +
                         "converted. It changes no file itself, so run it with `MigrateLog4j1ConfigurationFiles`, as " +
                         "`MigrateLog4j1Configuration` does, or the calls point at files that don't exist. `configureAndWatch` becomes a `monitorInterval` in the " +
                         "converted file. `BasicConfigurator.configure()` becomes Log4j 2.x's default console configuration " +
                         "with the root logger at `DEBUG`, as in Log4j 1.x. Calls that configure Log4j 1.x from `Properties`, " +
                         "streams, DOM elements or appenders built in code are left unchanged and listed in a data table.";

    @Override
    public Log4j1ConfigurationFiles getInitialValue(ExecutionContext ctx) {
        return new Log4j1ConfigurationFiles();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Log4j1ConfigurationFiles acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile) {
                    acc.scan((SourceFile) tree, ctx);
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Log4j1ConfigurationFiles acc) {
        return Preconditions.check(
                Preconditions.or(
                        new UsesType<>(PROPERTY_CONFIGURATOR, false),
                        new UsesType<>(DOM_CONFIGURATOR, false),
                        new UsesType<>(BASIC_CONFIGURATOR, false)),
                new JavaVisitor<ExecutionContext>() {
                    @Override
                    public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                        J.MethodInvocation m = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                        if (matchesAny(LOAD_FILE, m)) {
                            return loadFile(m, m.getArguments().get(0), ctx);
                        }
                        if (matchesAny(DO_CONFIGURE, m)) {
                            if (m.getSelect() instanceof J.NewClass &&
                                GET_LOGGER_REPOSITORY.matches(m.getArguments().get(1))) {
                                maybeRemoveImport("org.apache.log4j.LogManager");
                                return loadFile(m, m.getArguments().get(0), ctx);
                            }
                            report(m, "Only `new " + simpleName(m) + "().doConfigure(path, LogManager.getLoggerRepository())` " +
                                      "is converted; replace this call with Configurator.reconfigure by hand", ctx);
                            return m;
                        }
                        if (BASIC_CONFIGURE.matches(m) && !(getCursor().getParentTreeCursor().getValue() instanceof J.Block)) {
                            report(m, "Only a call that is a statement of its own is converted", ctx);
                            return m;
                        }
                        if (matchesAny(UNSUPPORTED, m)) {
                            report(m, unsupportedReason(m), ctx);
                        }
                        return m;
                    }

                    @Override
                    public J visitBlock(J.Block block, ExecutionContext ctx) {
                        J.Block b = (J.Block) super.visitBlock(block, ctx);
                        for (Statement statement : b.getStatements()) {
                            if (statement instanceof J.MethodInvocation && BASIC_CONFIGURE.matches((J.MethodInvocation) statement)) {
                                // Log4j 1 adds a console appender to the root logger, which stays at DEBUG
                                maybeRemoveImport(BASIC_CONFIGURATOR);
                                b = JavaTemplate.builder(
                                                "org.apache.logging.log4j.core.config.Configurator.reconfigure(new org.apache.logging.log4j.core.config.DefaultConfiguration());\n" +
                                                "org.apache.logging.log4j.core.config.Configurator.setRootLevel(org.apache.logging.log4j.Level.DEBUG);")
                                        .javaParser(JavaParser.fromJavaVersion().classpathFromResources(ctx, "log4j-api-2", "log4j-core-2"))
                                        .build()
                                        .apply(updateCursor(b), statement.getCoordinates().replace());
                                doAfterVisit(ShortenFullyQualifiedTypeReferences.modifyOnly(b));
                            }
                        }
                        return b;
                    }

                    private J loadFile(J.MethodInvocation m, Expression path, ExecutionContext ctx) {
                        // A literal in System.getProperty("log4j.configuration", "log4j.properties") is only the
                        // default, while the property names a Log4j 1 file at run time
                        boolean fromProperty = new JavaIsoVisitor<AtomicBoolean>() {
                            @Override
                            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, AtomicBoolean found) {
                                if (SYSTEM_PROPERTY.matches(method)) {
                                    found.set(true);
                                }
                                return super.visitMethodInvocation(method, found);
                            }
                        }.reduce(path, new AtomicBoolean(), getCursor()).get();
                        if (fromProperty) {
                            report(m, "The path comes from a system property, which may name a Log4j 1 configuration file " +
                                      "at run time; point it at a converted file and replace the call with " +
                                      "Configurator.reconfigure by hand", ctx);
                            return m;
                        }
                        // The call changes only together with the path, which has to name a converted file
                        List<J.Literal> literals = new JavaIsoVisitor<List<J.Literal>>() {
                            @Override
                            public J.Literal visitLiteral(J.Literal literal, List<J.Literal> found) {
                                if (literal.getValue() instanceof String) {
                                    found.add(literal);
                                }
                                return literal;
                            }
                        }.reduce(path, new ArrayList<>(), getCursor());
                        List<J.Literal> renamed = new ArrayList<>();
                        for (J.Literal literal : literals) {
                            Log4j1ConfigurationFiles.Reference reference = acc.reference((String) literal.getValue());
                            if (reference == null) {
                                continue;
                            }
                            if (reference.skipReason != null) {
                                report(m, "The configuration file is not converted, so the call is left unchanged. " +
                                          reference.skipReason, ctx);
                                return m;
                            }
                            renamed.add(literal);
                        }
                        if (renamed.isEmpty()) {
                            report(m, "The path doesn't name a Log4j 1 configuration file of the repository; convert the " +
                                      "file it loads and replace the call with Configurator.reconfigure by hand", ctx);
                            return m;
                        }
                        Expression newPath = (Expression) new JavaIsoVisitor<Integer>() {
                            @Override
                            public J.Literal visitLiteral(J.Literal literal, Integer p) {
                                if (renamed.contains(literal)) {
                                    String oldValue = (String) literal.getValue();
                                    String value = Log4j1ConfigurationFiles.rename(oldValue);
                                    String source = literal.getValueSource();
                                    if (source != null) {
                                        // The source escapes what the value holds, such as the \ of a Windows path,
                                        // so only the file name, which has nothing to escape, is replaced in it
                                        String oldName = oldValue.substring(Log4j1ConfigurationFiles.fileNameStart(oldValue));
                                        String newName = value.substring(Log4j1ConfigurationFiles.fileNameStart(value));
                                        int at = source.lastIndexOf(oldName);
                                        source = at < 0 ? source :
                                                source.substring(0, at) + newName + source.substring(at + oldName.length());
                                    }
                                    return literal.withValue(value).withValueSource(source);
                                }
                                return literal;
                            }
                        }.visitNonNull(path, 0, getCursor());

                        maybeRemoveImport(PROPERTY_CONFIGURATOR);
                        maybeRemoveImport(DOM_CONFIGURATOR);
                        maybeRemoveImport("org.apache.log4j.spi.LoggerRepository");
                        boolean url = TypeUtils.isOfClassType(path.getType(), "java.net.URL");
                        J replaced = JavaTemplate.builder(url ?
                                        "org.apache.logging.log4j.core.config.Configurator.reconfigure(java.net.URI.create(#{any(java.net.URL)}.toString()))" :
                                        "org.apache.logging.log4j.core.config.Configurator.reconfigure(new java.io.File(#{any(java.lang.String)}).toURI())")
                                .javaParser(JavaParser.fromJavaVersion().classpathFromResources(ctx, "log4j-api-2", "log4j-core-2"))
                                .build()
                                .apply(getCursor(), m.getCoordinates().replace(), newPath);
                        doAfterVisit(ShortenFullyQualifiedTypeReferences.modifyOnly(replaced));
                        return replaced;
                    }

                    private void report(J.MethodInvocation m, String reason, ExecutionContext ctx) {
                        JavaSourceFile cu = getCursor().firstEnclosingOrThrow(JavaSourceFile.class);
                        unmigrated.insertRow(ctx, new UnmigratedLog4j1Configuration.Row(
                                cu.getSourcePath().toString(), signature(m), reason));
                    }
                });
    }

    private static boolean matchesAny(MethodMatcher[] matchers, J.MethodInvocation m) {
        for (MethodMatcher matcher : matchers) {
            if (matcher.matches(m)) {
                return true;
            }
        }
        return false;
    }

    private static String simpleName(J.MethodInvocation m) {
        return m.getMethodType() == null ? "" : m.getMethodType().getDeclaringType().getClassName();
    }

    private static String signature(J.MethodInvocation m) {
        StringBuilder s = new StringBuilder(simpleName(m)).append('.').append(m.getSimpleName()).append('(');
        if (m.getMethodType() != null) {
            AtomicReference<String> separator = new AtomicReference<>("");
            m.getMethodType().getParameterTypes().forEach(type -> {
                String name = type.toString();
                s.append(separator.getAndSet(", ")).append(name.substring(name.lastIndexOf('.') + 1));
            });
        }
        return s.append(')').toString();
    }

    private static String unsupportedReason(J.MethodInvocation m) {
        String name = m.getSimpleName();
        String parameters = signature(m);
        if (parameters.endsWith("(Properties)")) {
            return "Log4j 1 configuration built in code has no Log4j 2 equivalent; move it to a configuration file or build " +
                   "a Log4j 2 configuration with ConfigurationBuilder";
        }
        if (parameters.endsWith("(InputStream)")) {
            return "Load the converted configuration file with Configurator.reconfigure instead of a stream";
        }
        if (parameters.endsWith("(Element)")) {
            return "Log4j 1 configuration built as a DOM has no Log4j 2 equivalent; load the converted file with " +
                   "Configurator.reconfigure instead";
        }
        if (parameters.endsWith("(Appender)")) {
            return "Appenders built in code have to be migrated by hand";
        }
        if ("resetConfiguration".equals(name)) {
            return "Log4j 2 has no counterpart of resetting the configuration; Configurator.reconfigure replaces it";
        }
        return "Replace this call with Configurator.reconfigure by hand";
    }
}
