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

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Issue;
import org.openrewrite.groovy.GroovyParser;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpec;

import static org.openrewrite.groovy.Assertions.groovy;
import static org.openrewrite.java.Assertions.java;

class LoggersNamedForEnclosingClassTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new LoggersNamedForEnclosingClass())
          .parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "slf4j-api-2"));
    }

    @DocumentExample
    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/65")
    @Test
    void shouldRenameLogger() {
        //language=java
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              class WrongClass {}
              class A {
                  Logger log = LoggerFactory.getLogger(WrongClass.class);
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              class WrongClass {}
              class A {
                  Logger log = LoggerFactory.getLogger(A.class);
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/69")
    @Test
    void shouldRenameLoggerFromMethodInvocationToClassForFinalClass() {
        //language=java
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              final class A {
                  Logger log = LoggerFactory.getLogger(getClass());
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              final class A {
                  Logger log = LoggerFactory.getLogger(A.class);
              }
              """
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/178")
    @Test
    void shouldRemoveUnusedImport() {
        //language=java
        rewriteRun(
          java(
            """
              package foo;
              public class WrongClass {}
              """
          ),
          java(
            """
              import foo.WrongClass;
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              class A {
                  Logger log = LoggerFactory.getLogger(WrongClass.class);
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              class A {
                  Logger log = LoggerFactory.getLogger(A.class);
              }
              """
          )
        );
    }

    @Test
    void shouldRenameLoggerFromGetClassWithCommentForFinalClass() {
        //language=java
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              final class A {
                  Logger log = LoggerFactory.getLogger(this./* the class */getClass());
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;
              final class A {
                  Logger log = LoggerFactory.getLogger(A.class);
              }
              """
          )
        );
    }

    @Test
    void groovyClassLiteralInCommandChain() {
        rewriteRun(
          spec -> spec.parser(GroovyParser.builder().classpathFromResource(new InMemoryExecutionContext(), "slf4j-api-2")),
          //language=groovy
          groovy(
            """
              import org.slf4j.LoggerFactory
              class WrongClass {}
              class A {
                  void method(Exception e) {
                      LoggerFactory.getLogger(WrongClass.class).error e.getMessage()
                  }
              }
              """,
            """
              import org.slf4j.LoggerFactory
              class WrongClass {}
              class A {
                  void method(Exception e) {
                      LoggerFactory.getLogger(A.class).error e.getMessage()
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void shouldNotChangeCorrectLoggerName() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  class A {
                      Logger log = LoggerFactory.getLogger(A.class);
                  }
                  """
              )
            );
        }

        @SuppressWarnings("JavadocReference")
        @Test
        void doNotChangeJavaDoc() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  class A {
                      /**
                       * @see org.slf4j.LoggerFactory#getLogger(Class)
                       */
                      void method() {
                      }
                  }
                  """
              )
            );
        }

        @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/101")
        @Test
        void doNotChangeGetClassOnNonFinalClass() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  class A {
                      Logger log = LoggerFactory.getLogger(getClass());
                  }
                  """
              )
            );
        }

        @Test
        void shouldNotReplaceLoggerInMethodForArgument() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  class A {
                      public Logger getLoggerFor(Class<?> clazz) {
                          return LoggerFactory.getLogger(clazz);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void shouldNotReplaceGetBeanType() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  class SomeProvider {
                      Class<?> getBeanType() {
                          return SomeProvider.class;
                      }
                  }
                  class A {
                      public Logger getLogger(SomeProvider provider) {
                          return LoggerFactory.getLogger(provider.getBeanType());
                      }
                  }
                  """
              )
            );
        }

        @Test
        void shouldNotChangeLoggerInStaticBlock() {
            //language=java
            rewriteRun(
              java(
                """
                  package ch.qos.logback.classic;
                  public class Logger implements org.slf4j.Logger {
                      public void setLevel(Object level) {}
                  }
                  """,
                SourceSpec::skip
              ),
              java(
                """
                  package foo;
                  public class A {}
                  """,
                SourceSpec::skip
              ),
              java(
                """
                  package foo;
                  import ch.qos.logback.classic.Logger;
                  import org.slf4j.LoggerFactory;
                  import org.slf4j.event.Level;
                  class ATest {
                      static { // We've seen this pattern to quickly change a log level of a different class
                          ((Logger) LoggerFactory.getLogger(A.class)).setLevel(Level.DEBUG);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void shouldNotChangeCorrectLoggerNameWithComment() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  class A {
                      Logger log = LoggerFactory.getLogger(A /* the class */ .class);
                  }
                  """
              )
            );
        }

        @Test
        void shouldNotChangeFullyQualifiedCorrectLoggerName() {
            //language=java
            rewriteRun(
              java(
                """
                  package foo;
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  class A {
                      Logger log = LoggerFactory.getLogger(foo.A.class);
                  }
                  """
              )
            );
        }

        @Test
        void shouldNotChangeNestedCorrectLoggerName() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  class Outer {
                      static class Inner {
                          Logger log = LoggerFactory.getLogger(Outer.Inner.class);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void shouldNotReplaceGetClassOfOtherObjectForFinalClass() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  final class A {
                      Logger getLoggerFor(Object other) {
                          return LoggerFactory.getLogger(other.getClass());
                      }
                  }
                  """
              )
            );
        }

        @Test
        void groovyThisClassOnNonFinalClass() {
            rewriteRun(
              spec -> spec.parser(GroovyParser.builder().classpathFromResource(new InMemoryExecutionContext(), "slf4j-api-2")),
              //language=groovy
              groovy(
                """
                  import org.slf4j.LoggerFactory
                  class A {
                      void method(Exception e) {
                          LoggerFactory.getLogger(this.class).error e.getMessage()
                      }
                  }
                  """
              )
            );
        }

        @Test
        void groovyThisClassInFieldOnNonFinalClass() {
            rewriteRun(
              spec -> spec.parser(GroovyParser.builder().classpathFromResource(new InMemoryExecutionContext(), "slf4j-api-2")),
              //language=groovy
              groovy(
                """
                  import org.slf4j.Logger
                  import org.slf4j.LoggerFactory
                  class A {
                      Logger log = LoggerFactory.getLogger(this.class)
                  }
                  """
              )
            );
        }
    }

    @Test
    void keepGetClassOfAnonymousClass() {
        //language=java
        rewriteRun(
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              final class Test {
                  final Logger own = LoggerFactory.getLogger(getClass());
                  final Object anonymous = new Object() {
                      final Logger field = LoggerFactory.getLogger(getClass());

                      @Override
                      public String toString() {
                          LoggerFactory.getLogger(this.getClass()).info("text");
                          return "";
                      }
                  };
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              final class Test {
                  final Logger own = LoggerFactory.getLogger(Test.class);
                  final Object anonymous = new Object() {
                      final Logger field = LoggerFactory.getLogger(getClass());

                      @Override
                      public String toString() {
                          LoggerFactory.getLogger(this.getClass()).info("text");
                          return "";
                      }
                  };
              }
              """
          )
        );
    }
}
