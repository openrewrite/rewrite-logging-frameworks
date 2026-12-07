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
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.properties.tree.Properties;
import org.openrewrite.xml.tree.Xml;

import java.nio.file.Path;
import java.util.*;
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

    private final Set<Path> paths = new HashSet<>();

    /**
     * The Log4j 1 configuration files, and for each the reason it is not converted, if any.
     */
    private final Map<Path, Optional<String>> log4j1Files = new LinkedHashMap<>();

    /**
     * The paths that {@code configureAndWatch} watches, with the delay in milliseconds.
     */
    private final Map<String, Long> watched = new HashMap<>();

    void scan(SourceFile sourceFile, ExecutionContext ctx) {
        Path path = sourceFile.getSourcePath();
        paths.add(path);
        if (sourceFile instanceof Properties.File) {
            Properties.File file = (Properties.File) sourceFile;
            if (Log4j1PropertiesReader.isLog4j1(file, isLog4jName(path))) {
                log4j1Files.put(path, !isLog4jName(path) && !Log4j1PropertiesReader.onlyLog4jKeys(file) ?
                        Optional.of("The file holds other settings besides Log4j 1's, so it is not replaced") :
                        Optional.empty());
            }
        } else if (sourceFile instanceof Xml.Document) {
            if (Log4j1XmlReader.isLog4j1((Xml.Document) sourceFile)) {
                log4j1Files.put(path, Optional.empty());
            }
        } else if (sourceFile instanceof J.CompilationUnit) {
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
                        // MigrateLog4j1Configurators rewrites the call when any string literal of its path names a
                        // converted file, such as in dir + "/log4j.properties", so each of them is watched
                        long watchDelay = delay;
                        new JavaIsoVisitor<Integer>() {
                            @Override
                            public J.Literal visitLiteral(J.Literal literal, Integer p) {
                                if (literal.getValue() instanceof String) {
                                    watched.put((String) literal.getValue(), watchDelay);
                                }
                                return literal;
                            }
                        }.visit(method.getArguments().get(0), 0);
                    }
                    return super.visitMethodInvocation(method, ctx);
                }
            }.visit(sourceFile, ctx);
        }
    }

    boolean isLog4j1(Path path) {
        return log4j1Files.containsKey(path);
    }

    /**
     * Why the Log4j 1 configuration file is not converted, or {@code null} when it is.
     */
    @Nullable
    String skipReason(Path path) {
        Optional<String> reason = log4j1Files.get(path);
        if (reason == null) {
            return "The file is not a Log4j 1 configuration";
        }
        if (reason.isPresent()) {
            return reason.get();
        }
        Path parent = path.getParent();
        String fileName = path.getFileName().toString();
        for (Path other : paths) {
            if (Objects.equals(other.getParent(), parent) && LOG4J2_CONFIG.matcher(other.getFileName().toString()).matches()) {
                return "The directory already has the Log4j 2 configuration " + other.getFileName();
            }
        }
        if ("log4j.properties".equals(fileName) && log4j1Files.containsKey(sibling(path, "log4j.xml"))) {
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
        return sibling(path, targetName(path.getFileName().toString()));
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

    private static Path sibling(Path path, String fileName) {
        Path parent = path.getParent();
        return parent == null ? path.getFileSystem().getPath(fileName) : parent.resolve(fileName);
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
     * What a path written in code refers to among the Log4j 1 configuration files.
     */
    static final class Reference {
        final List<Path> files;
        final @Nullable String skipReason;

        Reference(List<Path> files, @Nullable String skipReason) {
            this.files = files;
            this.skipReason = skipReason;
        }
    }

    /**
     * The Log4j 1 configuration files a path in code may name, matched by its trailing path segments, or {@code null}
     * when it names none of them.
     */
    @Nullable
    Reference reference(String literal) {
        List<Path> files = new ArrayList<>();
        String skipReason = null;
        for (Path file : log4j1Files.keySet()) {
            if (matches(literal, file)) {
                files.add(file);
                String reason = skipReason(file);
                if (reason != null) {
                    skipReason = file + ": " + reason;
                }
            }
        }
        return files.isEmpty() ? null : new Reference(files, skipReason);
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
