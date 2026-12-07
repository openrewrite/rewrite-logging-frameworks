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

import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Issue;
import org.openrewrite.config.Environment;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeQualityValidation;
import org.openrewrite.test.RecipeQualityValidation.ParserTypes;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpecs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.java.Assertions.srcMainJava;
import static org.openrewrite.maven.Assertions.pomXml;

class Log4j1ToSlf4j1Test implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(Environment.builder()
            .scanRuntimeClasspath("org.openrewrite.java.logging")
            .build()
            .activateRecipes("org.openrewrite.java.logging.slf4j.Log4j1ToSlf4j1"))
          .parser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "log4j-1.2.+"))
          .afterParser(JavaParser.fromJavaVersion()
            .classpathFromResources(new InMemoryExecutionContext(), "log4j-1.2.+", "slf4j-api-1.7"))
          // The migrated calls keep Log4j 1's method types, such as info(Object) where SLF4J has info(String)
          .recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build());
    }

    /**
     * The Log4j 1.x migration only runs in repositories that declare a Log4j 1.x dependency.
     */
    private static SourceSpecs log4j1Module(SourceSpecs... sources) {
        return mavenProject("project",
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.mycompany.app</groupId>
                  <artifactId>my-app</artifactId>
                  <version>1</version>
                  <dependencies>
                      <dependency>
                          <groupId>log4j</groupId>
                          <artifactId>log4j</artifactId>
                          <version>1.2.17</version>
                      </dependency>
                  </dependencies>
              </project>
              """,
            spec -> spec.after(pom -> assertThat(pom).doesNotContain("<groupId>log4j</groupId>").actual())
          ),
          srcMainJava(sources)
        );
    }

    @DocumentExample
    @Test
    void useLoggerFactory() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;

                class Test {
                    Logger logger0 = Logger.getLogger(Test.class);
                }
                """,
              """
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;

                class Test {
                    Logger logger0 = LoggerFactory.getLogger(Test.class);
                }
                """
            )
          )
        );
    }

    @Test
    void staticFinalLoggerIsStaticFinal() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;

                class A {
                    private static final Logger logger = Logger.getLogger(A.class);
                }
                """,
              """
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;

                class A {
                    private static final Logger logger = LoggerFactory.getLogger(A.class);
                }
                """
            ),
            java(
              """
                import org.apache.log4j.Logger;
                import org.apache.log4j.LogManager;

                class B {
                    private static final Logger logger = LogManager.getLogger(B.class);
                }
                """,
              """
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;

                class B {
                    private static final Logger logger = LoggerFactory.getLogger(B.class);
                }
                """
            ),
            java(
              """
                import org.apache.log4j.Logger;
                import org.apache.log4j.LogManager;

                class C {
                    private static final Logger logger = LogManager.getLogger("C");
                }
                """,
              """
                import org.slf4j.Logger;
                import org.slf4j.LoggerFactory;

                class C {
                    private static final Logger logger = LoggerFactory.getLogger("C");
                }
                """
            )
          )
        );
    }

    @Test
    void logLevelFatalToError() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;

                class Test {
                    static void method(Logger logger) {
                        logger.fatal("uh oh");
                    }
                }
                """,
              """
                import org.slf4j.Logger;

                class Test {
                    static void method(Logger logger) {
                        logger.error("uh oh");
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void logLevelIsEnabledFor() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;
                import org.apache.log4j.Priority;

                class Test {
                    static void method(Logger logger) {
                        if (logger.isEnabledFor(Priority.INFO)) {
                            logger.info("info");
                        }
                        if (logger.isEnabledFor(Priority.WARN)) {
                            logger.warn("warn");
                        }
                        if (logger.isEnabledFor(Priority.ERROR)) {
                            logger.error("error");
                        }
                    }
                }
                """,
              """
                import org.slf4j.Logger;

                class Test {
                    static void method(Logger logger) {
                        if (logger.isInfoEnabled()) {
                            logger.info("info");
                        }
                        if (logger.isWarnEnabled()) {
                            logger.warn("warn");
                        }
                        if (logger.isErrorEnabled()) {
                            logger.error("error");
                        }
                    }
                }
                """
            )
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/47")
    @Test
    void migrateMDC() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.log4j.MDC;

              class Test {
                  static void method() {
                      MDC.clear();
                  }
              }
              """,
            """
              import org.slf4j.MDC;

              class Test {
                  static void method() {
                      MDC.clear();
                  }
              }
              """
          )
        );
    }

    @Test
    void migrateMdcPutWithNonStringValueWrapsInStringValueOf() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.log4j.MDC;

              class Test {
                  static void method(Object value) {
                      MDC.put("key", value);
                  }
              }
              """,
            """
              import org.slf4j.MDC;

              class Test {
                  static void method(Object value) {
                      MDC.put("key", String.valueOf(value));
                  }
              }
              """
          )
        );
    }

    @Test
    void migrateMdcGetContextRetypesHashtableReceiverToMap() {
        //language=java
        rewriteRun(
          // Log4j1MdcGetContextToCopyOfContextMap retypes the declaration to the raw `Map`, where javac gives it `Map<String, String>`
          spec -> spec.recipeQualityValidation(RecipeQualityValidation.builder()
            .parserTypedTrees(ParserTypes.Erasure).build()),
          java(
            """
              import org.apache.log4j.MDC;

              import java.util.Hashtable;

              class Test {
                  static void method() {
                      Hashtable context = MDC.getContext();
                  }
              }
              """,
            """
              import org.slf4j.MDC;

              import java.util.Map;

              class Test {
                  static void method() {
                      Map<String, String> context = MDC.getCopyOfContextMap();
                  }
              }
              """
          )
        );
    }

    @Test
    void addSlf4jApiDependency() {
        rewriteRun(
          mavenProject("project",
            srcMainJava(
              //language=java
              java(
                """
                  import org.apache.log4j.Logger;

                  class Test {
                      Logger logger = Logger.getLogger(Test.class);
                  }
                  """,
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;

                  class Test {
                      Logger logger = LoggerFactory.getLogger(Test.class);
                  }
                  """
              )
            ),
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                    <dependencies>
                        <dependency>
                            <groupId>log4j</groupId>
                            <artifactId>log4j</artifactId>
                            <version>1.2.17</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(pom -> assertThat(pom)
                .contains("""
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                              <version>1.7.36</version>
                          </dependency>
                  """)
                .actual())
            )
          )
        );
    }

    @Test
    void loggerAndMdcOnLog4jOverSlf4j() {
        rewriteRun(
          mavenProject("project",
            srcMainJava(
              //language=java
              java(
                """
                  import org.apache.log4j.Logger;
                  import org.apache.log4j.MDC;

                  class Test {
                      Logger logger = Logger.getLogger(Test.class);

                      void method(String user) {
                          MDC.put("user", user);
                          logger.info("Hello " + user);
                      }
                  }
                  """,
                """
                  import org.slf4j.Logger;
                  import org.slf4j.LoggerFactory;
                  import org.slf4j.MDC;

                  class Test {
                      Logger logger = LoggerFactory.getLogger(Test.class);

                      void method(String user) {
                          MDC.put("user", user);
                          logger.info("Hello {}", user);
                      }
                  }
                  """
              )
            ),
            log4jOverSlf4jPom()
          )
        );
    }

    //language=xml
    private static final String LOG4J_OVER_SLF4J_POM = """
      <project>
          <groupId>com.mycompany.app</groupId>
          <artifactId>my-app</artifactId>
          <version>1</version>
          <dependencies>
              <dependency>
                  <groupId>org.slf4j</groupId>
                  <artifactId>log4j-over-slf4j</artifactId>
                  <version>1.7.36</version>
              </dependency>
          </dependencies>
      </project>
      """;

    /**
     * `Log4j1ToSlf4j1` adds `slf4j-api` wherever Java code uses Log4j 1.x, and adds no Log4j 2.x dependency here.
     */
    private static SourceSpecs log4jOverSlf4jPom() {
        return pomXml(LOG4J_OVER_SLF4J_POM,
          spec -> spec.after(pom -> assertThat(pom)
            .contains("<artifactId>log4j-over-slf4j</artifactId>", "<artifactId>slf4j-api</artifactId>")
            .doesNotContain("org.apache.logging.log4j")
            .actual())
        );
    }
}
