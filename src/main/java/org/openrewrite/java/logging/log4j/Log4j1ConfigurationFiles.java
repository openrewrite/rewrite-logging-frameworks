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

import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.SourceFile;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.properties.tree.Properties;
import org.openrewrite.xml.tree.Xml;

import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Log4j 1.x configuration files of a repository, which of them are converted to Log4j 2.x, the names they get,
 * and how often code watches them with {@code configureAndWatch}.
 */
final class Log4j1ConfigurationFiles {

    private static final Pattern LOG4J_NAME = Pattern.compile("(?i)(log4j)([._-][^/]*)?\\.(properties|xml)");
    private static final Pattern TEST_NAME = Pattern.compile("(?i)log4j-test\\.(properties|xml)");
    private static final Pattern LOG4J2_CONFIG = Pattern.compile("(?i)log4j2(-test)?(-spring)?\\.(properties|xml|ya?ml|json|jsn)");
    /**
     * {@code PropertyConfigurator} and {@code DOMConfigurator}, the only Log4j 1 types with this method.
     */
    private static final MethodMatcher CONFIGURE_AND_WATCH = new MethodMatcher("org.apache.log4j..* configureAndWatch(String, ..)");

    private final Set<Path> paths = new HashSet<>();

    /**
     * The Log4j 1 configuration files, other than files that hold other settings too.
     */
    private final Set<Path> log4j1Files = new HashSet<>();

    /**
     * The paths that {@code configureAndWatch} watches, with the delay in milliseconds.
     */
    private final Map<String, Long> watched = new HashMap<>();

    static TreeVisitor<?, ExecutionContext> scanner(Log4j1ConfigurationFiles acc) {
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

    private void scan(SourceFile sourceFile, ExecutionContext ctx) {
        Path path = sourceFile.getSourcePath();
        paths.add(path);
        if (sourceFile instanceof Properties.File) {
            Properties.File file = (Properties.File) sourceFile;
            if (Log4j1PropertiesReader.isLog4j1(file) && (isLog4jName(path) || Log4j1PropertiesReader.onlyLog4jSettings(file))) {
                log4j1Files.add(path);
            }
        } else if (sourceFile instanceof Xml.Document) {
            if (Log4j1XmlReader.isLog4j1((Xml.Document) sourceFile)) {
                log4j1Files.add(path);
            }
        } else if (sourceFile instanceof J.CompilationUnit && new UsesMethod<>(CONFIGURE_AND_WATCH).visit(sourceFile, ctx) != sourceFile) {
            new JavaIsoVisitor<ExecutionContext>() {
                @Override
                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                    if (CONFIGURE_AND_WATCH.matches(method)) {
                        long delay = 60_000; // FileWatchdog.DEFAULT_DELAY
                        if (method.getArguments().size() > 1) {
                            Expression arg = method.getArguments().get(1);
                            if (arg instanceof J.Literal && ((J.Literal) arg).getValue() instanceof Number) {
                                delay = ((Number) Objects.requireNonNull(((J.Literal) arg).getValue())).longValue();
                            }
                        }
                        for (J.Literal literal : pathLiterals(method.getArguments().get(0))) {
                            watched.put((String) Objects.requireNonNull(literal.getValue()), delay);
                        }
                    }
                    return super.visitMethodInvocation(method, ctx);
                }
            }.visit(sourceFile, ctx);
        }
    }

    /**
     * The string literals of a path in code, any of which may name a configuration file, as in
     * {@code dir + "/log4j.properties"}.
     */
    private static List<J.Literal> pathLiterals(Expression path) {
        return new JavaIsoVisitor<List<J.Literal>>() {
            @Override
            public J.Literal visitLiteral(J.Literal literal, List<J.Literal> found) {
                if (literal.getValue() instanceof String) {
                    found.add(literal);
                }
                return literal;
            }
        }.reduce(path, new ArrayList<>());
    }

    /**
     * Whether the file is a Log4j 1 configuration that is converted. It is not when the directory already has a Log4j 2
     * configuration, or when it is a {@code log4j.properties} beside a {@code log4j.xml}, which Log4j 1 reads instead.
     * Nor is a {@code log4j-test} file in {@code src/main}: Log4j 1 reads it only where code names it, while Log4j 2
     * would load the {@code log4j2-test} file it becomes in production, ahead of the main configuration.
     */
    boolean converts(Path path) {
        if (!log4j1Files.contains(path) ||
            TEST_NAME.matcher(path.getFileName().toString()).matches() && path.toString().replace('\\', '/').contains("src/main/")) {
            return false;
        }
        Path parent = path.getParent();
        for (Path other : paths) {
            if (Objects.equals(other.getParent(), parent) && LOG4J2_CONFIG.matcher(other.getFileName().toString()).matches()) {
                return false;
            }
        }
        if ("log4j.properties".equals(path.getFileName().toString()) && log4j1Files.contains(path.resolveSibling("log4j.xml"))) {
            return false;
        }
        Path target = target(path);
        return target.equals(path) || !paths.contains(target);
    }

    /**
     * The path of the converted file: {@code log4j.properties} becomes {@code log4j2.properties}, {@code log4j-test.xml}
     * becomes {@code log4j2-test.xml}, and a file of any other name keeps it.
     */
    static Path target(Path path) {
        return path.resolveSibling(targetName(path.getFileName().toString()));
    }

    static String targetName(String fileName) {
        Matcher m = LOG4J_NAME.matcher(fileName);
        if (!m.matches()) {
            return fileName;
        }
        return m.group(1) + "2" + (m.group(2) == null ? "" : m.group(2)) + "." + m.group(3);
    }

    private static boolean isLog4jName(Path path) {
        return LOG4J_NAME.matcher(path.getFileName().toString()).matches();
    }

    /**
     * The monitor interval in seconds for a converted file that code watches with {@code configureAndWatch}.
     */
    @Nullable
    String monitorInterval(Path path) {
        for (Map.Entry<String, Long> watch : watched.entrySet()) {
            if (matches(watch.getKey(), path)) {
                return String.valueOf(Math.max(1, (watch.getValue() + 999) / 1000));
            }
        }
        return null;
    }

    /**
     * The path written in code for the converted file, with the file name changed the way the file's is.
     */
    static String rename(String literal) {
        int start = fileNameStart(literal);
        return literal.substring(0, start) + targetName(literal.substring(start));
    }

    /**
     * Where the file name of a path written in code starts: after its last separator, or after a scheme such as
     * {@code file:} or {@code classpath:} that is followed by no separator.
     */
    static int fileNameStart(String literal) {
        return Math.max(Math.max(literal.lastIndexOf('/'), literal.lastIndexOf('\\')), literal.lastIndexOf(':')) + 1;
    }

    private static boolean matches(String literal, Path file) {
        String normalized = literal.trim().replace('\\', '/');
        for (String scheme : new String[]{"classpath:", "file:"}) {
            if (normalized.startsWith(scheme)) {
                normalized = normalized.substring(scheme.length());
            }
        }
        while (normalized.startsWith("/") || normalized.startsWith("./")) {
            normalized = normalized.substring(normalized.startsWith("/") ? 1 : 2);
        }
        if (normalized.isEmpty()) {
            return false;
        }
        String filePath = file.toString().replace('\\', '/');
        return filePath.equals(normalized) || filePath.endsWith("/" + normalized);
    }
}
