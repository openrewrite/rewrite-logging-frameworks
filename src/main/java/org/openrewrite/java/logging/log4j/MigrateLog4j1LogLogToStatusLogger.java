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

import lombok.Getter;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaParser;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.J;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class MigrateLog4j1LogLogToStatusLogger extends Recipe {

    private static final String LOG_LOG = "org.apache.log4j.helpers.LogLog";
    // debug, warn and error, with or without a Throwable, are the only LogLog methods that take a String
    private static final MethodMatcher DEBUG_WARN_ERROR = new MethodMatcher(LOG_LOG + " *(String, ..)");

    @Getter
    final Set<String> tags = new HashSet<>(Arrays.asList("logging", "log4j"));

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Getter
    final String displayName = "Migrate Log4j 1.x `LogLog` to Log4j 2.x `StatusLogger`";

    @Getter
    final String description = "Replaces the internal logging calls `LogLog.debug`, `LogLog.warn` and `LogLog.error` of " +
                               "Log4j 1.x, with or without a `Throwable`, by the same calls on " +
                               "`StatusLogger.getLogger()` of Log4j 2.x. `LogLog.setInternalDebugging` and " +
                               "`LogLog.setQuietMode` have no Log4j 2.x API counterpart and are left unchanged.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(DEBUG_WARN_ERROR), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = super.visitMethodInvocation(method, ctx);
                if (!DEBUG_WARN_ERROR.matches(m)) {
                    return m;
                }
                String code = "StatusLogger.getLogger()." + m.getSimpleName() + "(#{any(java.lang.String)}" +
                              (m.getArguments().size() == 2 ? ", #{any(java.lang.Throwable)})" : ")");
                maybeRemoveImport(LOG_LOG);
                maybeAddImport("org.apache.logging.log4j.status.StatusLogger");
                return JavaTemplate.builder(code)
                        .imports("org.apache.logging.log4j.status.StatusLogger")
                        .javaParser(JavaParser.fromJavaVersion().classpathFromResources(ctx, "log4j-api-2"))
                        .build()
                        .apply(getCursor(), m.getCoordinates().replace(), m.getArguments().toArray());
            }
        });
    }
}
