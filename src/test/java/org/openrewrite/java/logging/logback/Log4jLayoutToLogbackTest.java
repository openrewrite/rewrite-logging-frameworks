/*
 * Copyright 2024 the original author or authors.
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
package org.openrewrite.java.logging.logback;

import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeQualityValidation;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class Log4jLayoutToLogbackTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new Log4jLayoutToLogback())
          .parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "log4j-1.2.+"))
          .afterParser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(),
              "log4j-1.2.+",
              "logback-classic-1.3",
              "logback-core-1.3"))
          // The migrated calls keep Log4j 1's method types, such as getMessage() returning Object where Logback's returns String
          .recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build());
    }

    @DocumentExample
    @Test
    void layoutMigration() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.log4j.Layout;
              import org.apache.log4j.spi.LoggingEvent;

              class TrivialLayout extends Layout {

                  @Override
                  public void activateOptions() {
                      // there are no options to activate
                  }

                  @Override
                  public String format(LoggingEvent event) {
                      return event.getRenderedMessage();
                  }

                  @Override
                  public boolean ignoresThrowable() {
                      return true;
                  }
              }
              """,
            """
              import ch.qos.logback.classic.spi.ILoggingEvent;
              import ch.qos.logback.core.LayoutBase;

              class TrivialLayout extends LayoutBase<ILoggingEvent> {

                  @Override
                  public String doLayout(ILoggingEvent event) {
                      return event.getFormattedMessage();
                  }
              }
              """
          )
        );
    }

    @Test
    void layoutMigrationWithLifeCycle() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.log4j.Layout;
              import org.apache.log4j.spi.LoggingEvent;

              class TrivialLayout extends Layout {
                  @Override
                  public void activateOptions() {
                      System.out.println("starting...");
                  }

                  @Override
                  public String format(LoggingEvent event) {
                      return event.getRenderedMessage();
                  }

                  @Override
                  public boolean ignoresThrowable() {
                      return true;
                  }
              }
              """,
            """
              import ch.qos.logback.classic.spi.ILoggingEvent;
              import ch.qos.logback.core.LayoutBase;
              import ch.qos.logback.core.spi.LifeCycle;

              class TrivialLayout extends LayoutBase<ILoggingEvent> implements LifeCycle {
                  @Override
                  public void start() {
                      System.out.println("starting...");
                  }

                  @Override
                  public String doLayout(ILoggingEvent event) {
                      return event.getFormattedMessage();
                  }
              }
              """
          )
        );
    }

    @Test
    void keepMethodsOfOtherClasses() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.log4j.Layout;
              import org.apache.log4j.spi.LoggingEvent;

              class TrivialLayout extends Layout {
                  @Override
                  public void activateOptions() {
                  }

                  @Override
                  public String format(LoggingEvent event) {
                      return "";
                  }

                  @Override
                  public boolean ignoresThrowable() {
                      return true;
                  }

                  static class Options {
                      public void activateOptions() {
                          throw new IllegalStateException();
                      }
                  }

                  static class NoOptions extends Options {
                      @Override
                      public void activateOptions() {
                      }
                  }
              }
              """,
            """
              import ch.qos.logback.classic.spi.ILoggingEvent;
              import ch.qos.logback.core.LayoutBase;

              class TrivialLayout extends LayoutBase<ILoggingEvent> {

                  @Override
                  public String doLayout(ILoggingEvent event) {
                      return "";
                  }

                  static class Options {
                      public void activateOptions() {
                          throw new IllegalStateException();
                      }
                  }

                  static class NoOptions extends Options {
                      @Override
                      public void activateOptions() {
                      }
                  }
              }
              """
          )
        );
    }
}
