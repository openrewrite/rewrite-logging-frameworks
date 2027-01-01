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
package org.openrewrite.java.logging.slf4j;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.Issue;
import org.openrewrite.test.RecipeQualityValidation;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class JulParameterizedArgumentsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.slf4j.JulToSlf4j");
    }

    @DocumentExample
    @Test
    void parameterizedSingleArgument() {
        rewriteRun(
          // the template patches a method type together from JUL's `log` and the recipe marks it varargs, where javac picks a fixed-arity overload
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.log(Level.INFO, "INFO Log entry, param1: {0}", param1);
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.info("INFO Log entry, param1: {}", param1);
                  }
              }
              """
          )
        );
    }

    @Test
    void unescapeMessageFormatQuotes() {
        rewriteRun(
          // the template patches a method type together from JUL's `log` and the recipe marks it varargs, where javac picks a fixed-arity overload
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.log(Level.INFO, "Can''t find {0}", param1);
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.info("Can't find {}", param1);
                  }
              }
              """
          )
        );
    }

    @Test
    void escapeCharacters() {
        rewriteRun(
          // the template patches a method type together from JUL's `log` and the recipe marks it varargs, where javac picks a fixed-arity overload
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.log(Level.INFO, "page:\\fnext:{0}", param1);
                      logger.log(Level.INFO, "bell:\\bend:{0}", param1);
                      logger.log(Level.INFO, "path C:\\\\temp {0}", param1);
                      logger.log(Level.INFO, "say \\"{0}\\"", param1);
                      logger.log(Level.INFO, "a\\nb\\tc\\"d {0}", param1);
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.info("page:\\fnext:{}", param1);
                      logger.info("bell:\\bend:{}", param1);
                      logger.info("path C:\\\\temp {}", param1);
                      logger.info("say \\"{}\\"", param1);
                      logger.info("a\\nb\\tc\\"d {}", param1);
                  }
              }
              """
          )
        );
    }

    @Test
    void parameterizedArgumentArray() {
        rewriteRun(
          // ArgumentArrayToVarargs unpacks the array but keeps `info(String, Object...)`, where javac picks `info(String, Object, Object)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String param1, String param2) {
                      logger.log(Level.INFO, "INFO Log entry, param1: {0}, param2: {1}, etc", new String[]{ param1, param2 });
                      logger.log(Level.INFO, "INFO Log entry, param1: {0}, param2: {1}, etc", new Object[]{ param1, param2 });
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1, String param2) {
                      logger.info("INFO Log entry, param1: {}, param2: {}, etc", param1, param2);
                      logger.info("INFO Log entry, param1: {}, param2: {}, etc", param1, param2);
                  }
              }
              """
          )
        );
    }

    @Test
    void parameterizedArgumentArrayWithNoInitializer() {
        rewriteRun(
          // ArgumentArrayToVarargs drops the empty array but keeps `info(String, Object...)`, where javac picks `info(String)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger) {
                      logger.log(Level.INFO, "INFO Log entry", new String[]{});
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger) {
                      logger.info("INFO Log entry");
                  }
              }
              """
          )
        );
    }

    @Test
    void retainLoggedArgumentOrder() {
        rewriteRun(
          // ArgumentArrayToVarargs unpacks the array but keeps `info(String, Object...)`, where javac picks `info(String, Object, Object)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String param1, String param2) {
                      logger.log(Level.INFO, "INFO Log entry, param2: {1}, param1: {0}, etc", new String[]{ param1, param2 });
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1, String param2) {
                      logger.info("INFO Log entry, param2: {}, param1: {}, etc", param2, param1);
                  }
              }
              """
          )
        );
    }

    @Disabled("Skipped by `JulParameterizedArguments`, but incomplete changes seen from JUL -> Log4j -> Slf4j")
    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/pull/244#issuecomment-3140661425")
    @Test
    void arrayIdentifierArgument() {
        rewriteRun(
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String[] params) {
                      logger.log(Level.INFO, "INFO Log entry, param2: {1}, param1: {0}, etc", params);
                      logger.log(Level.INFO, "INFO Log entry, param1: {0}, param2: {1}, etc", params);
                  }
              }
              """
          )
        );
    }

    @Test
    void repeatLoggedArgumentAsNeeded() {
        rewriteRun(
          // the recipe repeats the logged argument but keeps the template's two-parameter `info(String, String)`, where javac picks `info(String, Object, Object)`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String param1, String param2) {
                      logger.log(Level.INFO, "INFO Log entry, param1: {0}, param1: {0}, etc", param1);
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1, String param2) {
                      logger.info("INFO Log entry, param1: {}, param1: {}, etc", param1, param1);
                  }
              }
              """
          )
        );
    }

    @Test
    void mapLogLevelsToCorrectMethod() {
        rewriteRun(
          // the template patches a method type together from JUL's `log` and the recipe marks it varargs, where javac picks a fixed-arity overload
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.log(Level.FINEST, "FINEST Log entry, param1: {0}", param1);
                      logger.log(Level.FINER, "FINER Log entry, param1: {0}", param1);
                      logger.log(Level.FINE, "FINE Log entry, param1: {0}", param1);
                      logger.log(Level.CONFIG, "CONFIG Log entry, param1: {0}", param1);
                      logger.log(Level.INFO, "INFO Log entry, param1: {0}", param1);
                      logger.log(Level.WARNING, "WARNING Log entry, param1: {0}", param1);
                      logger.log(Level.SEVERE, "SEVERE Log entry, param1: {0}", param1);
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.trace("FINEST Log entry, param1: {}", param1);
                      logger.trace("FINER Log entry, param1: {}", param1);
                      logger.debug("FINE Log entry, param1: {}", param1);
                      logger.info("CONFIG Log entry, param1: {}", param1);
                      logger.info("INFO Log entry, param1: {}", param1);
                      logger.warn("WARNING Log entry, param1: {}", param1);
                      logger.error("SEVERE Log entry, param1: {}", param1);
                  }
              }
              """
          )
        );
    }

    @Test
    void staticImportLevel() {
        rewriteRun(
          // the template patches a method type together from JUL's `log` and the recipe marks it varargs, where javac picks a fixed-arity overload
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Logger;
              import static java.util.logging.Level.INFO;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.log(INFO, "INFO Log entry, param1: {0}", param1);
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class Test {
                  void method(Logger logger, String param1) {
                      logger.info("INFO Log entry, param1: {}", param1);
                  }
              }
              """
          )
        );
    }

    @Test
    void levelVariableLeadsToPartialConversion() {
        rewriteRun(
          // SLF4J's Logger has no log(Level, ..), so the call is left for a person to finish
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().compilableOutput(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Logger;
              import java.util.logging.Level;

              class Test {
                  void method(Logger logger, Level level, String param1) {
                      // No way to determine the replacement logging method
                      logger.log(level, "INFO Log entry, param1: {0}", param1);
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              import java.util.logging.Level;

              class Test {
                  void method(Logger logger, Level level, String param1) {
                      // No way to determine the replacement logging method
                      logger.log(level, "INFO Log entry, param1: {0}", param1);
                  }
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/165")
    @Test
    void placeholderCountExceedsArgumentCount() {
        rewriteRun(
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
          // language=java
          java(
            """
              import java.util.Arrays;
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, String[] a) {
                      logger.log(Level.FINEST, "Elements for {0} are {1}", new Object[]{Arrays.asList(a)});
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              import java.util.Arrays;

              class Test {
                  void method(Logger logger, String[] a) {
                      logger.trace("Elements for {} are {1}", Arrays.asList(a));
                  }
              }
              """
          )
        );
    }

    @Test
    void placeholderWithFormatLeadsToPartialConversion() {
        rewriteRun(
          // SLF4J has no placeholder with a format, so the call is left for a person to finish
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().compilableOutput(false).build()),
          // language=java
          java(
            """
              import java.util.logging.Level;
              import java.util.logging.Logger;

              class Test {
                  void method(Logger logger, int count) {
                      logger.log(Level.INFO, "Count {0,number,#}", count);
                      logger.log(Level.INFO, "Count {0} of {1, number}", new Object[]{count, 5});
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              import java.util.logging.Level;

              class Test {
                  void method(Logger logger, int count) {
                      logger.log(Level.INFO, "Count {0,number,#}", count);
                      logger.log(Level.INFO, "Count {0} of {1, number}", new Object[]{count, 5});
                  }
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/273")
    @Nested
    class EscapedCharactersInFormatString {

        @Test
        void quotedParameters() {
            rewriteRun(
              // the template patches a method type together from JUL's `log` and the recipe marks it varargs, where javac picks a fixed-arity overload
              spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
              // language=java
              java(
                """
                  import java.util.logging.Level;
                  import java.util.logging.Logger;

                  class Test {
                      void method(Logger logger, String param1) {
                          logger.log(Level.SEVERE, "Log message with quoted parameter \\"{0}\\"", param1);
                      }
                  }
                  """,
                """
                  import org.slf4j.Logger;

                  class Test {
                      void method(Logger logger, String param1) {
                          logger.error("Log message with quoted parameter \\"{}\\"", param1);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void backslashInFormatString() {
            rewriteRun(
              // the template patches a method type together from JUL's `log` and the recipe marks it varargs, where javac picks a fixed-arity overload
              spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build()),
              // language=java
              java(
                """
                  import java.util.logging.Level;
                  import java.util.logging.Logger;

                  class Test {
                      void method(Logger logger, String param1) {
                          logger.log(Level.INFO, "Path: C:\\\\Users\\\\{0}", param1);
                      }
                  }
                  """,
                """
                  import org.slf4j.Logger;

                  class Test {
                      void method(Logger logger, String param1) {
                          logger.info("Path: C:\\\\Users\\\\{}", param1);
                      }
                  }
                  """
              )
            );
        }
    }
}
