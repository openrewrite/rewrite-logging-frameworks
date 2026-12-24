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
package org.openrewrite.java.logging.slf4j;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class WrapExpensiveLogStatementsInConditionalsSlf4j2Test implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new WrapExpensiveLogStatementsInConditionals(null))
          .parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "slf4j-api-2"));
    }

    @DocumentExample
    @Test
    void convertToFluentApiWithExpensiveArgument() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      logger.info("Result: {}", calculateResult());
                      logger.info("This was {} and {}", doExpensiveOperation(), "bar");
                  }

                  String calculateResult() {
                      return "result";
                  }

                  String doExpensiveOperation() {
                      return "foo";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      logger.atInfo().addArgument(() -> calculateResult()).log("Result: {}");
                      logger.atInfo().addArgument(() -> doExpensiveOperation()).addArgument("bar").log("This was {} and {}");
                  }

                  String calculateResult() {
                      return "result";
                  }

                  String doExpensiveOperation() {
                      return "foo";
                  }
              }
              """
          )
        );
    }

    @CsvSource(textBlock = """
      info, Info
      debug, Debug
      trace, Trace
      """)
    @ParameterizedTest
    void allLogMethodsWithFluentApi(String method, String level) {
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      logger.%s("SomeString {}, {}", "some param", expensiveOp());
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """.formatted(method),
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      logger.at%s().addArgument("some param").addArgument(() -> expensiveOp()).log("SomeString {}, {}");
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """.formatted(level)
          )
        );
    }

    @Test
    void useMethodReferencesForSimpleMethodCalls() {
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      logger.info("Value: {}", computeValue());
                      logger.debug("Complex: {}", computeValue() + " suffix");
                  }

                  String computeValue() {
                      return "value";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      logger.atInfo().addArgument(() -> computeValue()).log("Value: {}");
                      logger.atDebug().addArgument(() -> computeValue() + " suffix").log("Complex: {}");
                  }

                  String computeValue() {
                      return "value";
                  }
              }
              """
          )
        );
    }

    @Test
    void setCauseForTrailingThrowable() {
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e) {
                      logger.debug("An error occurred while processing value {}", computeValue(), e);
                  }

                  String computeValue() {
                      return "value" + hashCode();
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e) {
                      logger.atDebug().addArgument(() -> computeValue()).setCause(e).log("An error occurred while processing value {}");
                  }

                  String computeValue() {
                      return "value" + hashCode();
                  }
              }
              """
          )
        );
    }

    @Test
    void keepThrowableAsArgumentWhenConsumedByPlaceholder() {
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e) {
                      logger.debug("Processing {} failed with {}", computeValue(), e);
                  }

                  String computeValue() {
                      return "value" + hashCode();
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e) {
                      logger.atDebug().addArgument(() -> computeValue()).addArgument(e).log("Processing {} failed with {}");
                  }

                  String computeValue() {
                      return "value" + hashCode();
                  }
              }
              """
          )
        );
    }

    @Test
    void expensiveMessageAlongsideArgumentsIsSupplied() {
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e, String value) {
                      logger.debug(buildMessage(), value);
                      logger.debug(buildMessage(), e);
                  }

                  String buildMessage() {
                      return "message" + hashCode();
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e, String value) {
                      logger.atDebug().addArgument(value).log(() -> buildMessage());
                      logger.atDebug().addArgument(e).log(() -> buildMessage());
                  }

                  String buildMessage() {
                      return "message" + hashCode();
                  }
              }
              """
          )
        );
    }

    @Test
    void useSetMessage() {
        rewriteRun(
          spec -> spec.recipe(new WrapExpensiveLogStatementsInConditionals("SET_MESSAGE")),
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e) {
                      logger.debug("Value was {}", computeValue());
                      logger.debug("An error occurred while processing value {}", computeValue(), e);
                      logger.info(expensiveOp());
                      logger.info(expensiveOp(), computeValue());
                  }

                  String computeValue() {
                      return "value" + hashCode();
                  }

                  String expensiveOp() {
                      return "expensive" + hashCode();
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, Exception e) {
                      logger.atDebug().setMessage("Value was {}").addArgument(() -> computeValue()).log();
                      logger.atDebug().setMessage("An error occurred while processing value {}").addArgument(() -> computeValue()).setCause(e).log();
                      logger.atInfo().setMessage(() -> expensiveOp()).log();
                      logger.atInfo().setMessage(() -> expensiveOp()).addArgument(() -> computeValue()).log();
                  }

                  String computeValue() {
                      return "value" + hashCode();
                  }

                  String expensiveOp() {
                      return "expensive" + hashCode();
                  }
              }
              """
          )
        );
    }

    @Test
    void handleBlocksWithExpensiveOperationsUsingFluentApi() {
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      System.out.println("an unrelated statement");
                      logger.info(expensiveOp());
                      logger.info("SomeString {}", "some param");
                      logger.info("SomeString {}", expensiveOp());
                      System.out.println("another unrelated statement");
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      System.out.println("an unrelated statement");
                      logger.atInfo().log(() -> expensiveOp());
                      logger.info("SomeString {}", "some param");
                      logger.atInfo().addArgument(() -> expensiveOp()).log("SomeString {}");
                      System.out.println("another unrelated statement");
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """
          )
        );
    }

    @Test
    void keepMarkerInFluentApi() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.Marker;

              class A {
                  void method(Logger logger, Marker marker, Exception e) {
                      logger.debug(marker, "Result: {}", calculateResult(), e);
                  }

                  String calculateResult() {
                      return "result";
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.Marker;

              class A {
                  void method(Logger logger, Marker marker, Exception e) {
                      logger.atDebug().addMarker(marker).addArgument(() -> calculateResult()).setCause(e).log("Result: {}");
                  }

                  String calculateResult() {
                      return "result";
                  }
              }
              """
          )
        );
    }

    @Test
    void useConditionalWhenLambdaWouldCaptureNonEffectivelyFinalVariable() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, int count) {
                      for (int i = 0; i < count; i++) {
                          logger.debug("Item {}", calculateResult(i));
                      }
                  }

                  String calculateResult(int i) {
                      return "result";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, int count) {
                      for (int i = 0; i < count; i++) {
                          if (logger.isDebugEnabled()) {
                              logger.debug("Item {}", calculateResult(i));
                          }
                      }
                  }

                  String calculateResult(int i) {
                      return "result";
                  }
              }
              """
          )
        );
    }

    @Test
    void useConditionalWhenLambdaWouldThrowCheckedException() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              import java.io.IOException;

              class A {
                  void method(Logger logger) throws IOException {
                      logger.debug("Loaded {}", load());
                  }

                  String load() throws IOException {
                      return "loaded";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              import java.io.IOException;

              class A {
                  void method(Logger logger) throws IOException {
                      if (logger.isDebugEnabled()) {
                          logger.debug("Loaded {}", load());
                      }
                  }

                  String load() throws IOException {
                      return "loaded";
                  }
              }
              """
          )
        );
    }

    @Test
    void convertInsideIfThatDoesNotCheckLogLevel() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, boolean flag) {
                      if (flag) {
                          logger.info("Result: {}", calculateResult());
                      }
                  }

                  String calculateResult() {
                      return "result";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, boolean flag) {
                      if (flag) {
                          logger.atInfo().addArgument(() -> calculateResult()).log("Result: {}");
                      }
                  }

                  String calculateResult() {
                      return "result";
                  }
              }
              """
          )
        );
    }

    @Test
    void useConditionalWhenCapturedVariableIsIncrementedInParentheses() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      int count = 0;
                      (count)++;
                      logger.debug("Item {}", calculateResult(count));
                  }

                  String calculateResult(int i) {
                      return "result";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger) {
                      int count = 0;
                      (count)++;
                      if (logger.isDebugEnabled()) {
                          logger.debug("Item {}", calculateResult(count));
                      }
                  }

                  String calculateResult(int i) {
                      return "result";
                  }
              }
              """
          )
        );
    }

    @Test
    void useFluentApiWhenOnlyAnotherVariableOfTheSameNameIsReassigned() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, int[] items) {
                      for (int i = 0; i < items.length; i++) {
                          items[i] = 0;
                      }
                      for (int i : items) {
                          logger.debug("Item {}", calculateResult(i));
                      }
                  }

                  String calculateResult(int i) {
                      return "result";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger logger, int[] items) {
                      for (int i = 0; i < items.length; i++) {
                          items[i] = 0;
                      }
                      for (int i : items) {
                          logger.atDebug().addArgument(() -> calculateResult(i)).log("Item {}");
                      }
                  }

                  String calculateResult(int i) {
                      return "result";
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void doNotConvertWithoutExpensiveArguments() {
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      String simpleField = "field";

                      void method(Logger logger) {
                          logger.info("Simple message");
                          logger.info("Message with {}", "literal");
                          logger.info("Message with {}", simpleField);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotConvertRecordComponentAccessors() {
            rewriteRun(
              java(
                """
                  record Track(String title, String artist) {}
                  """
              ),
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      void method(Logger logger, Track track) {
                          logger.info("Track: {}", track.title());
                          logger.info("Track: {} by {}", track.title(), track.artist());
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotConvertAlreadyFluentApi() {
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      void method(Logger logger) {
                          logger.atInfo().log("Some message");
                          logger.atDebug().addArgument("arg").log("With {}");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void doNotDeferSideEffects() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      int count;

                      void method(Logger logger) {
                          logger.debug("Item {}", String.valueOf(count++));
                          logger.debug("Item {} {}", count++, calculateResult());
                      }

                      String calculateResult() {
                          return "result";
                      }
                  }
                  """
              )
            );
        }
    }
}
