/*
 * Copyright 2025 the original author or authors.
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
package org.openrewrite.java.logging;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeQualityValidation;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

@SuppressWarnings("RedundantArrayCreation")
class ArgumentArrayToVarargsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ArgumentArrayToVarargs())
          .parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "slf4j-api-2"));
    }

    @DocumentExample
    @Test
    void objectArrayToVarargs() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              class Test {
                  Logger logger;
                  void method() {
                      logger.info("Message {} {} {}", new Object[]{"old", "style", "args"});
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              class Test {
                  Logger logger;
                  void method() {
                      logger.info("Message {} {} {}", "old", "style", "args");
                  }
              }
              """
          )
        );
    }

    @Test
    void emptyObjectArray() {
        rewriteRun(
          // the call keeps `info(String, Object...)` once the empty array is dropped, where javac picks `info(String)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          //language=java
          java(
            """
              import org.slf4j.Logger;
              class Test {
                  Logger logger;
                  void method() {
                      logger.info("Message without placeholders", new Object[]{});
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              class Test {
                  Logger logger;
                  void method() {
                      logger.info("Message without placeholders");
                  }
              }
              """
          )
        );
    }

    @Test
    void singleElementArray() {
        rewriteRun(
          // the call keeps `warn(String, Object...)` once the array's element becomes the argument, where javac picks `warn(String, Object)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          //language=java
          java(
            """
              import org.slf4j.Logger;
              class Test {
                  Logger logger;
                  void method() {
                      logger.warn("Single placeholder: {}", new Object[]{"value"});
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              class Test {
                  Logger logger;
                  void method() {
                      logger.warn("Single placeholder: {}", "value");
                  }
              }
              """
          )
        );
    }

    @Test
    void changesIncorrectly() {
        rewriteRun(
          //language=java
          java(
            """
              import java.lang.reflect.Method;

              class A {
                  void something(Method method, Object object) {
                      method.invoke(object, new Object[]{});
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @SuppressWarnings("ConfusingArgumentToVarargsMethod")
        @Test
        void nonObjectArrayNotConverted() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  class Test {
                      Logger logger;
                      void method() {
                          logger.info("Message {}", new String[]{"test"});
                      }
                  }
                  """
              )
            );
        }

        @Test
        void notLastArgumentNotConverted() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  class Test {
                      Logger logger;
                      void method() {
                          logger.info("Message {} {}", new Object[]{"test"}, "other");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void variableArrayNotConverted() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  class Test {
                      Logger logger;
                      void method() {
                          Object[] args = {"old", "style", "args"};
                          logger.info("Message {} {} {}", args);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void notVarargsMethodParameterTypeNotConverted() {
            rewriteRun(
              //language=java
              java(
                """
                  import java.util.logging.Level;
                  import java.util.logging.Logger;
                  class Test {
                      Logger logger;
                      void method(Level level, String msg, Object o) {
                          logger.log(level, msg, new Object[]{o});
                      }
                  }
                  """
              )
            );
        }
    }

    @Test
    void singleElementThatWouldBecomeTheArray() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              class Test {
                  void method(Logger logger, String[] ids, Object[] values) {
                      logger.warn("Ids: {}", new Object[]{ids});
                      logger.warn("Values: {}", new Object[]{values});
                      logger.warn("Null: {}", new Object[]{null});
                  }
              }
              """
          )
        );
    }

    @Test
    void arrayWithASizeHoldsNulls() {
        rewriteRun(
          // the call keeps `info(String, Object...)` once the empty array is dropped, where javac picks `info(String)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          //language=java
          java(
            """
              import org.slf4j.Logger;
              class Test {
                  void method(Logger logger) {
                      logger.info("{} {}", new Object[2]);
                      logger.info("{} {}", new Object[0]);
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              class Test {
                  void method(Logger logger) {
                      logger.info("{} {}", new Object[2]);
                      logger.info("{} {}");
                  }
              }
              """
          )
        );
    }

    @Test
    void singleElementWhoseTypeDependsOnTheCall() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              abstract class Test {
                  abstract <T> T find(String name);

                  void method(Logger logger, String[] ids, boolean known) {
                      logger.warn("Found: {}", new Object[]{find("id")});
                      logger.warn("Ids: {}", new Object[]{known ? ids : null});
                  }
              }
              """
          )
        );
    }

    @Test
    void singleThrowableIsKeptForLog4j() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "log4j-api-2")),
          //language=java
          java(
            """
              import org.apache.logging.log4j.Level;
              import org.apache.logging.log4j.Logger;
              import org.apache.logging.log4j.Marker;

              class Test {
                  void method(Logger logger, Marker marker, RuntimeException e) {
                      logger.error("Failed: {}", new Object[]{e});
                      logger.error("Failed: {}", new Object[]{(e)});
                      logger.error(marker, "Failed: {}", new Object[]{e});
                      logger.log(Level.ERROR, "Failed: {}", new Object[]{e});
                      try {
                          method(logger, marker, e);
                      } catch (IllegalArgumentException | IllegalStateException both) {
                          logger.error("Failed: {}", new Object[]{both});
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void throwableAfterAnotherElementForLog4j() {
        rewriteRun(
          // the call keeps `error(String, Object...)` once the array is unpacked, where javac picks `error(String, Object, Object)`
          spec -> spec.parser(JavaParser.fromJavaVersion()
              .classpathFromResources(new InMemoryExecutionContext(), "log4j-api-2"))
            .recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          //language=java
          java(
            """
              import org.apache.logging.log4j.Logger;

              class Test {
                  void method(Logger logger, RuntimeException e) {
                      logger.error("Failed {}: {}", new Object[]{"a", e});
                  }
              }
              """,
            """
              import org.apache.logging.log4j.Logger;

              class Test {
                  void method(Logger logger, RuntimeException e) {
                      logger.error("Failed {}: {}", "a", e);
                  }
              }
              """
          )
        );
    }

    @Test
    void singleThrowableForSlf4j() {
        rewriteRun(
          // the call keeps `error(String, Object...)` once the array is unpacked, where javac picks `error(String, Throwable)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, RuntimeException e) {
                      logger.error("Failed: {}", new Object[]{e});
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, RuntimeException e) {
                      logger.error("Failed: {}", e);
                  }
              }
              """
          )
        );
    }
}
