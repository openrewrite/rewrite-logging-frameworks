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
import org.junit.jupiter.params.provider.ValueSource;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class WrapExpensiveLogStatementsInConditionalsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new WrapExpensiveLogStatementsInConditionals(null))
          .parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "slf4j-api-1.7.+"));
    }

    @DocumentExample
    @Test
    void documentationExample() {
        //language=java
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      LOG.debug("SomeString {}, {}", "some param", expensiveOp());
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      if (LOG.isDebugEnabled()) {
                          LOG.debug("SomeString {}, {}", "some param", expensiveOp());
                      }
                  }

                  String expensiveOp() {
                      return "expensive";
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
    void allLogMethods(String method, String check) {
        //language=java
        rewriteRun(
          java(
                  """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      LOG.%s("SomeString {}, {}", "some param", expensiveOp());
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """.formatted(method),
                  """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      if (LOG.is%sEnabled()) {
                          LOG.%s("SomeString {}, {}", "some param", expensiveOp());
                      }
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """.formatted(check, method)
          )
        );
    }

    @Test
    void handleBlocksWithExpensiveOperations() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      System.out.println("an unrelated statement");
                      LOG.info(expensiveOp());
                      LOG.info("SomeString {}", "some param");
                      LOG.info("SomeString {}", expensiveOp());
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
                  void method(Logger LOG) {
                      System.out.println("an unrelated statement");
                      if (LOG.isInfoEnabled()) {
                          LOG.info(expensiveOp());
                          LOG.info("SomeString {}", "some param");
                          LOG.info("SomeString {}", expensiveOp());
                      }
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
    void wrapWhenLogLevelCheckIsOneSideOfOr() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG, boolean flag) {
                      if (flag || LOG.isInfoEnabled()) {
                          LOG.info("SomeString {}", expensiveOp());
                      }
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG, boolean flag) {
                      if (flag || LOG.isInfoEnabled()) {
                          if (LOG.isInfoEnabled()) {
                              LOG.info("SomeString {}", expensiveOp());
                          }
                      }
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
    void wrapInElseOfLogLevelCheck() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG, boolean flag) {
                      if (LOG.isInfoEnabled() && flag) {
                          LOG.info("Verbose");
                      } else {
                          LOG.info("SomeString {}", expensiveOp());
                      }
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG, boolean flag) {
                      if (LOG.isInfoEnabled() && flag) {
                          LOG.info("Verbose");
                      } else {
                          if (LOG.isInfoEnabled()) {
                              LOG.info("SomeString {}", expensiveOp());
                          }
                      }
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
    void partiallyPrecheckedStatements() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      String s = "message";
                      LOG.info("SomeString {}", "some param");
                      if (LOG.isInfoEnabled()) {
                          LOG.info("SomeString {}", expensiveOp());
                      }
                      LOG.info(expensiveOp());
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      String s = "message";
                      if (LOG.isInfoEnabled()) {
                          LOG.info("SomeString {}", "some param");
                          LOG.info("SomeString {}", expensiveOp());
                          LOG.info(expensiveOp());
                      }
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
    void differentLogLevelStatements() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      String s = "message";
                      LOG.info("SomeString {}", "some param");
                      LOG.info("SomeString {}", expensiveOp());
                      LOG.debug("SomeString {}", "some param");
                      LOG.debug(expensiveOp());
                      LOG.info(expensiveOp());
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      String s = "message";
                      if (LOG.isInfoEnabled()) {
                          LOG.info("SomeString {}", "some param");
                          LOG.info("SomeString {}", expensiveOp());
                      }
                      if (LOG.isDebugEnabled()) {
                          LOG.debug("SomeString {}", "some param");
                          LOG.debug(expensiveOp());
                      }
                      if (LOG.isInfoEnabled()) {
                          LOG.info(expensiveOp());
                      }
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
    void logStatementsInOuterIf() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      if (expensiveOp().equals("test")) {
                          String s = "message";
                          LOG.info("SomeString {}", "some param");
                          LOG.info("SomeString {}", expensiveOp());
                          LOG.debug("SomeString {}", "some param");
                          LOG.debug(expensiveOp());
                          LOG.info(expensiveOp());
                      }
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      if (expensiveOp().equals("test")) {
                          String s = "message";
                          if (LOG.isInfoEnabled()) {
                              LOG.info("SomeString {}", "some param");
                              LOG.info("SomeString {}", expensiveOp());
                          }
                          if (LOG.isDebugEnabled()) {
                              LOG.debug("SomeString {}", "some param");
                              LOG.debug(expensiveOp());
                          }
                          if (LOG.isInfoEnabled()) {
                              LOG.info(expensiveOp());
                          }
                      }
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
    void lambdas() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import java.util.Optional;

              class A {
                  void method(Optional<String> op, Logger LOG) {
                      op.ifPresent(s -> {
                          LOG.info("SomeString {}", s);
                          LOG.info("SomeString {}", expensiveOp());
                      });
                      op.ifPresent(s -> LOG.info("SomeString {}", expensiveOp()));
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              import java.util.Optional;

              class A {
                  void method(Optional<String> op, Logger LOG) {
                      op.ifPresent(s -> {
                          if (LOG.isInfoEnabled()) {
                              LOG.info("SomeString {}", s);
                              LOG.info("SomeString {}", expensiveOp());
                          }
                      });
                      op.ifPresent(s -> LOG.info("SomeString {}", expensiveOp()));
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
    void unrelatedIf() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      LOG.info("Going to do something {}", expensiveOp());
                      if (expensiveOp().equals("test")) {
                          LOG.info("Doing Something {}", expensiveOp());
                          return;
                      }
                      expensiveOp();
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      if (LOG.isInfoEnabled()) {
                          LOG.info("Going to do something {}", expensiveOp());
                      }
                      if (expensiveOp().equals("test")) {
                          if (LOG.isInfoEnabled()) {
                              LOG.info("Doing Something {}", expensiveOp());
                          }
                          return;
                      }
                      expensiveOp();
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
    void whiteSpaceAndComments() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      System.out.println();

                      // Log this as Info
                      LOG.info("Do something {}", expensiveOp());

                      // Log this also
                      LOG.info("Do something else {}", expensiveOp());
                      // And this
                      LOG.info("Do something different {}", expensiveOp());

                      System.out.println();
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger LOG) {
                      System.out.println();

                      if (LOG.isInfoEnabled()) {
                          // Log this as Info
                          LOG.info("Do something {}", expensiveOp());

                          // Log this also
                          LOG.info("Do something else {}", expensiveOp());
                          // And this
                          LOG.info("Do something different {}", expensiveOp());
                      }

                      System.out.println();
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
    void leaveSurroundingFormatting() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import java.lang.StringBuilder;

              class A {
                  String method(Logger LOG, StringBuilder builder) {
                          System.out.println();

                      // Log this as Info
                      LOG.info("Do something {}", expensiveOp());

                      // Log this also
                      LOG.info("Do something else {}", expensiveOp());
                      // And this
                      LOG.info("Do something different {}", expensiveOp());

                      return builder
                                                  .append("test")
                                          .append(1)
                                 .append(true)
                                 .toString();
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              import java.lang.StringBuilder;

              class A {
                  String method(Logger LOG, StringBuilder builder) {
                          System.out.println();

                      if (LOG.isInfoEnabled()) {
                          // Log this as Info
                          LOG.info("Do something {}", expensiveOp());

                          // Log this also
                          LOG.info("Do something else {}", expensiveOp());
                          // And this
                          LOG.info("Do something different {}", expensiveOp());
                      }

                      return builder
                                                  .append("test")
                                          .append(1)
                                 .append(true)
                                 .toString();
                  }

                  String expensiveOp() {
                      return "expensive";
                  }
              }
              """
          )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
      "notAGetter()", // not a getter
      "new A()", // allocating a new object
      "new A().getClass()", // allocating a new object first
      "input.getBytes(StandardCharsets.UTF_16)", // getter with an argument
      "getClass().getName()", // getter on a method invocation expression
      "optional.get()", // not a getter
      "A.getExpensive()", // static getter likely to use external resources or allocate things
      "getExpensive()", // static getter likely to use external resources or allocate things
      "342 + input", // allocating a new string
      "\"foo\" + getClass()", // allocating a new string
      "true && isSomething(1)", // boolean getter with an argument
      "input == null ? notAGetter() : input", // ternary with an expensive branch
      "(Object) notAGetter()", // cast of an expensive expression
    })
    void wrapWhenExpensiveArgument(String logArgument) {
        //language=java
        rewriteRun(
          java(
                  """
              import java.nio.charset.StandardCharsets;
              import java.util.Optional;
              import org.slf4j.Logger;

              class A {
                  void method(Logger log, String input, Optional<String> optional, boolean boolVariable) {
                      log.info("{}", %s);
                  }

                  String notAGetter() {
                      return "property";
                  }

                  static String getExpensive() {
                      return "expensive";
                  }

                  boolean isSomething(int i) {
                      return true;
                  }
              }
              """.formatted(logArgument),
                  """
              import java.nio.charset.StandardCharsets;
              import java.util.Optional;
              import org.slf4j.Logger;

              class A {
                  void method(Logger log, String input, Optional<String> optional, boolean boolVariable) {
                      if (log.isInfoEnabled()) {
                          log.info("{}", %s);
                      }
                  }

                  String notAGetter() {
                      return "property";
                  }

                  static String getExpensive() {
                      return "expensive";
                  }

                  boolean isSomething(int i) {
                      return true;
                  }
              }
              """.formatted(logArgument)
          )
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
      "input", // identifier alone
      "getClass()", // a getter
      "log.getName()", // a getter
      "34 + 78", // literal
      "8344", // literal
      "\"like, literally!\"", // literal
      "\"one\" + \"two\" + \"three\"", // compile time literal
      "\"one\" + 1", // compile time literal
      "true && false", // boolean literal
      "true && isSomething()", // boolean literal and boolean getter
      "true && boolVariable || isSomething()", // boolean literal and boolean variable
      "field", // field identifier
      "this.field", // field access
      "this.field.isEmpty()", // getter on a field access
      "(Object) input", // cast
      "array[0]", // array access
      "input == null ? \"none\" : input", // ternary with cheap parts
      "!boolVariable", // negation
    })
    void dontWrapWhenCheapArgument(String logArgument) {
        //language=java
        rewriteRun(
          java(
                  """
              import org.slf4j.Logger;

              class A {
                  String field;

                  void method(Logger log, String input, boolean boolVariable, String[] array) {
                      log.info("{}", %s);
                  }

                  boolean isSomething() {
                      return true;
                  }
              }
              """.formatted(logArgument)
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void leaveCheapLogLines() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      void method(Logger LOG) {
                          String s = "message";
                          LOG.info("SomeString {}", "some param");
                          LOG.info("SomeString {}", s);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void leaveLogLinesInIfWithOtherChecks() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      void method(Logger LOG) {
                          String s = "message";
                          LOG.info("SomeString {}", "some param");
                          if(LOG.isInfoEnabled()) {
                              LOG.info("SomeString {}", expensiveOp());
                          }
                          if(1 == 1 && LOG.isInfoEnabled()) {
                              LOG.info("SomeString {}", expensiveOp());
                          }
                          if (LOG.isInfoEnabled() && expensiveOp().equals("test")) {
                              LOG.info("SomeString {}", expensiveOp());
                          }
                          if (LOG.isInfoEnabled()) {
                              if (expensiveOp().equals("test")) {
                                  LOG.info("SomeString {}", expensiveOp());
                              }
                          }
                          LOG.info("SomeString {}", s);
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
        void dontWrapSideEffects() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      int count;

                      void method(Logger log) {
                          log.info("{}", String.valueOf(count++));
                          log.info("{} {}", count += 2, notAGetter());
                      }

                      String notAGetter() {
                          return "property";
                      }
                  }
                  """
              )
            );
        }

        @Test
        void dontWrapRecordComponentAccessor() {
            //language=java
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
                      void method(Logger log, Track track) {
                          log.info("Track: {}", track.title());
                          log.info("Track: {} by {}", track.title(), track.artist());
                      }
                  }
                  """
              )
            );
        }

        @Test
        void ignoreLoggerMethodReferencesInJavadoc() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;

                  class A {
                      Logger log;

                      /**
                       * @see org.slf4j.Logger#debug(java.lang.String, java.lang.Object...)
                       * @see org.slf4j.Logger#info(String, Object[])
                       */
                      void m(String s) {
                          log.debug(s);
                      }
                  }
                  """
              )
            );
        }
    }

    @Test
    void checkLevelWhereArrayElementsAreTheArguments() {
        //language=java
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "slf4j-api-2.+")),
          java(
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger log, Object[] values) {
                      log.info("{} {}", values());
                      log.info(message(), values);
                  }

                  void oneValue(Logger log, Object[] values) {
                      log.info(message(), (Object) values);
                  }

                  Object[] values() {
                      return new Object[]{"a", "b"};
                  }

                  String message() {
                      return "{} {}";
                  }
              }
              """,
            """
              import org.slf4j.Logger;

              class A {
                  void method(Logger log, Object[] values) {
                      if (log.isInfoEnabled()) {
                          log.info("{} {}", values());
                          log.info(message(), values);
                      }
                  }

                  void oneValue(Logger log, Object[] values) {
                      log.atInfo().addArgument((Object) values).log(() -> message());
                  }

                  Object[] values() {
                      return new Object[]{"a", "b"};
                  }

                  String message() {
                      return "{} {}";
                  }
              }
              """
          )
        );
    }
}
