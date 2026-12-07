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

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class MigrateLog4j1LogLogToStatusLoggerTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new MigrateLog4j1LogLogToStatusLogger())
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "log4j-1"))
          .afterParser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
            "log4j-1", "log4j-api-2.+"));
    }

    @DocumentExample
    @Test
    void logLogToStatusLogger() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.log4j.helpers.LogLog;

              class Test {
                  void method(Throwable t) {
                      LogLog.debug("debug", t);
                      LogLog.warn("warn");
                      LogLog.error("error", t);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.status.StatusLogger;

              class Test {
                  void method(Throwable t) {
                      StatusLogger.getLogger().debug("debug", t);
                      StatusLogger.getLogger().warn("warn");
                      StatusLogger.getLogger().error("error", t);
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void leaveSettingsWithoutCounterpart() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.apache.log4j.helpers.LogLog;

                  class Test {
                      void method() {
                          LogLog.setInternalDebugging(true);
                          LogLog.setQuietMode(true);
                      }
                  }
                  """
              )
            );
        }
    }
}
