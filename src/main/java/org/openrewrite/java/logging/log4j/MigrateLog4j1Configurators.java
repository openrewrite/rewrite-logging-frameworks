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
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.SourceFile;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.*;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaCoordinates;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeUtils;

import java.util.Objects;

@EqualsAndHashCode(callSuper = false)
@Value
public class MigrateLog4j1Configurators extends Recipe {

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
            new MethodMatcher(PROPERTY_CONFIGURATOR + " doConfigure(String, org.apache.log4j.spi.LoggerRepository)"),
            new MethodMatcher(PROPERTY_CONFIGURATOR + " doConfigure(java.net.URL, org.apache.log4j.spi.LoggerRepository)"),
            new MethodMatcher(DOM_CONFIGURATOR + " configure(String)"),
            new MethodMatcher(DOM_CONFIGURATOR + " configure(java.net.URL)"),
            new MethodMatcher(DOM_CONFIGURATOR + " configureAndWatch(String, ..)"),
            new MethodMatcher(DOM_CONFIGURATOR + " doConfigure(String, org.apache.log4j.spi.LoggerRepository)"),
            new MethodMatcher(DOM_CONFIGURATOR + " doConfigure(java.net.URL, org.apache.log4j.spi.LoggerRepository)")
    };

    private static final MethodMatcher BASIC_CONFIGURE = new MethodMatcher(BASIC_CONFIGURATOR + " configure()");

    String displayName = "Migrate Log4j 1.x configurator calls to Log4j 2.x `Configurator`";

    String description = "Replaces the calls of Log4j 1.x's `PropertyConfigurator` and `DOMConfigurator` that load a " +
                         "configuration file with `Configurator.reconfigure` of Log4j 2.x Core, and renames a `log4j.properties` " +
                         "or `log4j.xml` in the path to the `log4j2.properties` or `log4j2.xml` that " +
                         "`MigrateLog4j1ConfigurationFiles` converts it to. `BasicConfigurator.configure()` becomes Log4j 2.x's " +
                         "default console configuration with the root logger at `DEBUG`, as in Log4j 1.x. Calls that configure " +
                         "Log4j 1.x from `Properties`, streams, DOM elements or appenders built in code, and calls outside Java sources, are left unchanged.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesType<>("org.apache.log4j..*", false),
                new JavaVisitor<ExecutionContext>() {
                    @Override
                    public boolean isAcceptable(SourceFile sourceFile, ExecutionContext ctx) {
                        // The templates and the import changes are Java's, so Kotlin, Groovy and Scala are left alone
                        return sourceFile instanceof J.CompilationUnit;
                    }

                    @Override
                    public J visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                        J.MethodInvocation m = (J.MethodInvocation) super.visitMethodInvocation(method, ctx);
                        for (MethodMatcher matcher : LOAD_FILE) {
                            if (matcher.matches(m)) {
                                return loadFile(m, ctx);
                            }
                        }
                        if (BASIC_CONFIGURE.matches(m) && !(getCursor().getParentTreeCursor().getValue() instanceof J.Block)) {
                            return basicConfigure(getCursor(), m.getCoordinates().replace(), true, ctx);
                        }
                        return m;
                    }

                    @Override
                    public J visitBlock(J.Block block, ExecutionContext ctx) {
                        J.Block b = (J.Block) super.visitBlock(block, ctx);
                        for (Statement statement : b.getStatements()) {
                            if (statement instanceof J.MethodInvocation && BASIC_CONFIGURE.matches((J.MethodInvocation) statement)) {
                                b = basicConfigure(updateCursor(b), statement.getCoordinates().replace(), false, ctx);
                            }
                        }
                        return b;
                    }

                    /**
                     * Log4j 1 adds a console appender to the root logger, which stays at DEBUG. That takes two
                     * statements, so a call that is the body of an {@code if}, a loop or a lambda gets braces.
                     */
                    private <J2 extends J> J2 basicConfigure(Cursor cursor, JavaCoordinates coordinates, boolean braces, ExecutionContext ctx) {
                        maybeRemoveImport(BASIC_CONFIGURATOR);
                        J2 replaced = JavaTemplate.builder((braces ? "{\n" : "") +
                                                           "org.apache.logging.log4j.core.config.Configurator.reconfigure(new org.apache.logging.log4j.core.config.DefaultConfiguration());\n" +
                                                           "org.apache.logging.log4j.core.config.Configurator.setRootLevel(org.apache.logging.log4j.Level.DEBUG);" +
                                                           (braces ? "\n}" : ""))
                                .javaParser(JavaParser.fromJavaVersion().classpathFromResources(ctx, "log4j-api-2", "log4j-core-2"))
                                .build()
                                .apply(cursor, coordinates);
                        doAfterVisit(ShortenFullyQualifiedTypeReferences.modifyOnly(replaced));
                        return replaced;
                    }

                    private J loadFile(J.MethodInvocation m, ExecutionContext ctx) {
                        Expression path = m.getArguments().get(0);
                        Expression newPath = (Expression) new JavaIsoVisitor<Integer>() {
                            @Override
                            public J.Literal visitLiteral(J.Literal literal, Integer p) {
                                if (!(literal.getValue() instanceof String)) {
                                    return literal;
                                }
                                String oldValue = (String) Objects.requireNonNull(literal.getValue());
                                String value = Log4j1ConfigurationFiles.rename(oldValue);
                                String source = literal.getValueSource();
                                if (value.equals(oldValue)) {
                                    return literal;
                                }
                                if (source == null) {
                                    return literal.withValue(value);
                                }
                                // The source escapes what the value holds, such as the \ of a Windows path, so only the
                                // file name, which has nothing to escape, is replaced in it
                                String oldName = oldValue.substring(Log4j1ConfigurationFiles.fileNameStart(oldValue));
                                String newName = value.substring(Log4j1ConfigurationFiles.fileNameStart(value));
                                int at = source.lastIndexOf(oldName);
                                return literal.withValue(value).withValueSource(at < 0 ? source :
                                        source.substring(0, at) + newName + source.substring(at + oldName.length()));
                            }
                        }.visitNonNull(path, 0, getCursor());

                        maybeRemoveImport(PROPERTY_CONFIGURATOR);
                        maybeRemoveImport(DOM_CONFIGURATOR);
                        maybeRemoveImport("org.apache.log4j.LogManager");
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
                });
    }
}
