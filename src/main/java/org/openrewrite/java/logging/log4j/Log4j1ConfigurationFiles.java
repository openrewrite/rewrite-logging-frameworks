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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Log4j 1.x configuration files of a repository, which of them are converted to Log4j 2.x, and the names they get.
 * Both {@link MigrateLog4j1ConfigurationFiles} and {@link MigrateLog4j1Configurators} scan for it, so a path in
 * code is rewritten exactly when the file it names is converted.
 */
final class Log4j1ConfigurationFiles {

    private static final Pattern LOG4J_NAME = Pattern.compile("(?i)(log4j)([._-][^/]*)?\\.(properties|xml)");
    private static final Pattern LOG4J2_CONFIG = Pattern.compile("(?i)log4j2(-test)?(-spring)?\\.(properties|xml|ya?ml|json|jsn)");
    private static final MethodMatcher CONFIGURE_AND_WATCH_PROPERTIES =
            new MethodMatcher("org.apache.log4j.PropertyConfigurator configureAndWatch(String, ..)");
    private static final MethodMatcher CONFIGURE_AND_WATCH_XML =
            new MethodMatcher("org.apache.log4j.xml.DOMConfigurator configureAndWatch(String, ..)");
    private static final MethodMatcher SYSTEM_PROPERTY = new MethodMatcher("java.lang.System getProperty(String, String)");

    private final Set<Path> paths = new HashSet<>();

    /**
     * The Log4j 1 configuration files, and for each the reason it is not converted, if any.
     */
    private final Map<Path, @Nullable String> log4j1Files = new LinkedHashMap<>();

    /**
     * The paths that {@code configureAndWatch} watches, with the delay in milliseconds.
     */
    private final Map<String, Long> watched = new HashMap<>();

    /**
     * Records the Log4j 1 configuration files, and with {@code watches} also the files that code watches with
     * {@code configureAndWatch}.
     */
    static TreeVisitor<?, ExecutionContext> scanner(Log4j1ConfigurationFiles acc, boolean watches) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile) {
                    acc.scan((SourceFile) tree, watches, ctx);
                }
                return tree;
            }
        };
    }

    private void scan(SourceFile sourceFile, boolean watches, ExecutionContext ctx) {
        Path path = sourceFile.getSourcePath();
        paths.add(path);
        if (sourceFile instanceof Properties.File) {
            Properties.File file = (Properties.File) sourceFile;
            boolean log4jName = isLog4jName(path);
            if (Log4j1PropertiesReader.isLog4j1(file, log4jName)) {
                log4j1Files.put(path, !log4jName && !Log4j1PropertiesReader.onlyLog4jKeys(file) ?
                        "The file holds other settings besides Log4j 1's, so it is not replaced" : null);
            }
        } else if (sourceFile instanceof Xml.Document) {
            if (Log4j1XmlReader.isLog4j1((Xml.Document) sourceFile)) {
                log4j1Files.put(path, null);
            }
        } else if (watches && sourceFile instanceof J.CompilationUnit &&
                   (new UsesMethod<>(CONFIGURE_AND_WATCH_PROPERTIES).visit(sourceFile, ctx) != sourceFile ||
                    new UsesMethod<>(CONFIGURE_AND_WATCH_XML).visit(sourceFile, ctx) != sourceFile)) {
            new JavaIsoVisitor<ExecutionContext>() {
                @Override
                public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                    if (CONFIGURE_AND_WATCH_PROPERTIES.matches(method) || CONFIGURE_AND_WATCH_XML.matches(method)) {
                        long delay = 60_000; // FileWatchdog.DEFAULT_DELAY
                        if (method.getArguments().size() > 1) {
                            Expression arg = method.getArguments().get(1);
                            if (arg instanceof J.Literal && ((J.Literal) arg).getValue() instanceof Number) {
                                delay = ((Number) Objects.requireNonNull(((J.Literal) arg).getValue())).longValue();
                            }
                        }
                        List<J.Literal> literals = pathLiterals(method.getArguments().get(0));
                        if (literals != null) {
                            for (J.Literal literal : literals) {
                                watched.put((String) Objects.requireNonNull(literal.getValue()), delay);
                            }
                        }
                    }
                    return super.visitMethodInvocation(method, ctx);
                }
            }.visit(sourceFile, ctx);
        }
    }

    /**
     * The string literals of a path in code, any of which may name a configuration file, as in
     * {@code dir + "/log4j.properties"}. Returns {@code null} for a path read from a system property, whose literal is
     * only the default, as in {@code System.getProperty("log4j.configuration", "log4j.properties")}.
     */
    static @Nullable List<J.Literal> pathLiterals(Expression path) {
        AtomicBoolean fromProperty = new AtomicBoolean();
        List<J.Literal> literals = new JavaIsoVisitor<List<J.Literal>>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, List<J.Literal> found) {
                if (SYSTEM_PROPERTY.matches(method)) {
                    fromProperty.set(true);
                }
                return super.visitMethodInvocation(method, found);
            }

            @Override
            public J.Literal visitLiteral(J.Literal literal, List<J.Literal> found) {
                if (literal.getValue() instanceof String) {
                    found.add(literal);
                }
                return literal;
            }
        }.reduce(path, new ArrayList<>());
        return fromProperty.get() ? null : literals;
    }

    boolean isLog4j1(Path path) {
        return log4j1Files.containsKey(path);
    }

    /**
     * Why the Log4j 1 configuration file is not converted, or {@code null} when it is.
     */
    @Nullable
    String skipReason(Path path) {
        String reason = log4j1Files.get(path);
        if (reason != null) {
            return reason;
        }
        Path parent = path.getParent();
        String fileName = path.getFileName().toString();
        for (Path other : paths) {
            if (Objects.equals(other.getParent(), parent) && LOG4J2_CONFIG.matcher(other.getFileName().toString()).matches()) {
                return "The directory already has the Log4j 2 configuration " + other.getFileName();
            }
        }
        if ("log4j.properties".equals(fileName) && log4j1Files.containsKey(path.resolveSibling("log4j.xml"))) {
            return "Log4j 1 reads log4j.xml in its place, which is converted instead";
        }
        Path target = target(path);
        if (!target.equals(path) && paths.contains(target)) {
            return "The directory already has a " + target.getFileName();
        }
        return null;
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
     * Whether a path in code names a Log4j 1 configuration file, matched by its trailing path segments.
     */
    boolean namesLog4j1File(String literal) {
        for (Path file : log4j1Files.keySet()) {
            if (matches(literal, file)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Why a Log4j 1 configuration file a path in code names is not converted, with the file's path.
     */
    @Nullable
    String skipReasonOfReference(String literal) {
        for (Path file : log4j1Files.keySet()) {
            String reason = matches(literal, file) ? skipReason(file) : null;
            if (reason != null) {
                return file + ": " + reason;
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
