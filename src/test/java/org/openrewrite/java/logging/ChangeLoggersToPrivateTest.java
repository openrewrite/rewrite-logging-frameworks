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
import org.openrewrite.kotlin.KotlinParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.kotlin.Assertions.kotlin;

class ChangeLoggersToPrivateTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new ChangeLoggersToPrivate())
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
            "log4j-1",
            "slf4j-api-2",
            "log4j-api-2.+"));
    }

    @DocumentExample
    @Test
    void changePublicSlf4jLoggerPrivate() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Test {
                  public static final Logger LOGGER = LoggerFactory.getLogger(Test.class);
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Test {
                  private static final Logger LOGGER = LoggerFactory.getLogger(Test.class);
              }
              """
          )
        );
    }

    @Test
    void changePublicLog4j2LoggerPrivate() {
        rewriteRun(
          //language=java
          java(
            """
              import org.apache.logging.log4j.Logger;
              import org.apache.logging.log4j.LogManager;

              class Test {
                  public static final Logger LOGGER = LogManager.getLogger(Test.class);
              }
              """,
            """
              import org.apache.logging.log4j.Logger;
              import org.apache.logging.log4j.LogManager;

              class Test {
                  private static final Logger LOGGER = LogManager.getLogger(Test.class);
              }
              """
          )
        );
    }

    @Test
    void changeProtectedLog4jLoggerPrivate() {
        rewriteRun(
          //language=java
          java(
            """
              import org.apache.log4j.Logger;

              class Test {
                  protected Logger log = Logger.getLogger(Test.class);
              }
              """,
            """
              import org.apache.log4j.Logger;

              class Test {
                  private Logger log = Logger.getLogger(Test.class);
              }
              """
          )
        );
    }

    @Test
    void changeDefaultJulLoggerPrivate() {
        rewriteRun(
          //language=java
          java(
            """
              import java.util.logging.Logger;

              class Test {
                  static final Logger LOG = Logger.getLogger(Test.class.getName());
              }
              """,
            """
              import java.util.logging.Logger;

              class Test {
                  private static final Logger LOG = Logger.getLogger(Test.class.getName());
              }
              """
          )
        );
    }

    @Test
    void changeLoggerOnlyUsedByNestedClass() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              public class Outer {
                  protected static final Logger LOG = LoggerFactory.getLogger(Outer.class);

                  static class Inner {
                      void method() {
                          LOG.info("nested");
                      }
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              public class Outer {
                  private static final Logger LOG = LoggerFactory.getLogger(Outer.class);

                  static class Inner {
                      void method() {
                          LOG.info("nested");
                      }
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void keepExistingPrivateLogger() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  class Test {
                      private final Logger logger = LoggerFactory.getLogger(Test.class);
                  }
                  """
              )
            );
        }

        @Test
        void notALoggerField() {
            rewriteRun(
              //language=java
              java(
                """
                  class Test {
                      public String name = "test";
                      protected int count = 0;
                  }
                  """
              )
            );
        }

        @Test
        void loggerInInterfaceShouldNotChange() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  interface Constants {
                      Logger logger = LoggerFactory.getLogger(Constants.class);
                  }
                  """
              )
            );
        }

        @Test
        void loggerInAnnotationTypeShouldNotChange() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  @interface Audited {
                      Logger logger = LoggerFactory.getLogger(Audited.class);
                  }
                  """
              )
            );
        }

        @Test
        void loggerInAbstractClassShouldNotChange() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  abstract class Constants {
                      Logger logger = LoggerFactory.getLogger(Constants.class);
                  }
                  """
              )
            );
        }

        @Test
        void localVariableLoggerShouldNotChange() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  class Test {
                      public void doSomething() {
                          Logger localLog = LoggerFactory.getLogger(Test.class);
                          localLog.info("Hello");
                      }
                  }
                  """
              )
            );
        }

        @Test
        void keepLoggerUsedByOtherClasses() {
            rewriteRun(
              //language=java
              java(
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  public class Base {
                      protected static final Logger LOG = LoggerFactory.getLogger(Base.class);
                      public static final Logger SHARED = LoggerFactory.getLogger("shared");
                  }
                  """
              ),
              java(
                """
                  class Sub extends Base {
                      void method() {
                          LOG.info("inherited");
                          Base.SHARED.info("shared");
                      }
                  }
                  """
              )
            );
        }
    }

    @Test
    void keepLoggerInheritedByNestedClass() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Test {
                  static Logger log = LoggerFactory.getLogger("outer");

                  static class Base {
                      Logger log = LoggerFactory.getLogger("base");
                  }

                  static class Child extends Base {
                      void method() {
                          log.info("logs as base");
                      }
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Test {
                  private static Logger log = LoggerFactory.getLogger("outer");

                  static class Base {
                      Logger log = LoggerFactory.getLogger("base");
                  }

                  static class Child extends Base {
                      void method() {
                          log.info("logs as base");
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void keepLoggerInheritedByInnerOrAnonymousClass() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Test {
                  Logger log;

                  Test(String name) {
                      log = LoggerFactory.getLogger(name);
                  }

                  class Child extends Test {
                      Child() {
                          super("child");
                      }

                      void method() {
                          log.info("logs as child");
                      }
                  }
              }
              """
          ),
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Other {
                  Logger log = LoggerFactory.getLogger("other");

                  Other child() {
                      return new Other() {
                          void method() {
                              log.info("a logger of its own");
                          }
                      };
                  }
              }
              """
          )
        );
    }

    @Test
    void changeLoggerReachedThroughItsOwnClass() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Test {
                  static Logger log = LoggerFactory.getLogger(Test.class);

                  static class Child extends Test {
                      void method(Test test) {
                          log.info("the static field of the enclosing class");
                          super.log.info("by its own type");
                          test.log.info("by its own type");
                      }
                  }
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              class Test {
                  private static Logger log = LoggerFactory.getLogger(Test.class);

                  static class Child extends Test {
                      void method(Test test) {
                          log.info("the static field of the enclosing class");
                          super.log.info("by its own type");
                          test.log.info("by its own type");
                      }
                  }
              }
              """
          )
        );
    }

    @Test
    void keepFieldOfSerializableClassWithoutSerialVersionUid() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              import java.io.Serializable;

              class Order implements Serializable {
                  static final Logger LOGGER = LoggerFactory.getLogger(Order.class);
              }

              class OrderException extends RuntimeException {
                  public static final Logger LOGGER = LoggerFactory.getLogger(OrderException.class);
              }
              """
          )
        );
    }

    @Test
    void changeFieldOfSerializableClassWithSerialVersionUid() {
        rewriteRun(
          //language=java
          java(
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              import java.io.Serializable;

              class Versioned implements Serializable {
                  private static final long serialVersionUID = 1L;
                  static final Logger LOGGER = LoggerFactory.getLogger(Versioned.class);
              }

              enum Color {
                  RED;
                  static final Logger LOGGER = LoggerFactory.getLogger(Color.class);
              }
              """,
            """
              import org.slf4j.Logger;
              import org.slf4j.LoggerFactory;

              import java.io.Serializable;

              class Versioned implements Serializable {
                  private static final long serialVersionUID = 1L;
                  private static final Logger LOGGER = LoggerFactory.getLogger(Versioned.class);
              }

              enum Color {
                  RED;
                  private static final Logger LOGGER = LoggerFactory.getLogger(Color.class);
              }
              """
          )
        );
    }

    @Test
    void keepKotlinPropertyThatIsOpenOrOverrides() {
        rewriteRun(
          spec -> spec.parser(KotlinParser.builder().classpathFromResources(new InMemoryExecutionContext(), "slf4j-api-2")),
          //language=kotlin
          kotlin(
            """
              import org.slf4j.Logger
              import org.slf4j.LoggerFactory

              interface Logs {
                  val logger: Logger
              }

              open class Test : Logs {
                  override val logger: Logger = LoggerFactory.getLogger("logs")
                  open val other: Logger = LoggerFactory.getLogger("other")
                  val own: Logger = LoggerFactory.getLogger("own")
              }
              """,
            """
              import org.slf4j.Logger
              import org.slf4j.LoggerFactory

              interface Logs {
                  val logger: Logger
              }

              open class Test : Logs {
                  override val logger: Logger = LoggerFactory.getLogger("logs")
                  open val other: Logger = LoggerFactory.getLogger("other")
                  private val own: Logger = LoggerFactory.getLogger("own")
              }
              """
          )
        );
    }
}
