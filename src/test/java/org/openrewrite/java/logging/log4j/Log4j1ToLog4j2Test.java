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
package org.openrewrite.java.logging.log4j;

import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.Issue;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeQualityValidation;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpecs;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.java.Assertions.*;
import static org.openrewrite.maven.Assertions.pomXml;

class Log4j1ToLog4j2Test implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.log4j.Log4j1ToLog4j2")
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "log4j-1"))
          .afterParser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
            "log4j-1",
            "log4j-api-2.+",
            "log4j-core-2.+"))
          // The migrated calls keep Log4j 1's method types, such as info(Object) where javac picks Log4j 2's info(String)
          .recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build());
    }

    /// The Log4j 1.x migration only runs in repositories that declare a Log4j 1.x dependency.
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
    void loggerToLogManager() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;

                class Test {
                    Logger logger = Logger.getLogger(Test.class);
                }
                """,
              """
                import org.apache.logging.log4j.Logger;
                import org.apache.logging.log4j.LogManager;

                class Test {
                    Logger logger = LogManager.getLogger(Test.class);
                }
                """
            )
          )
        );
    }

    @Test
    void getRootLoggerToLogManager() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;
                class Test {
                    Logger logger0 = Logger.getRootLogger();
                }
                """,
              """
                import org.apache.logging.log4j.Logger;
                import org.apache.logging.log4j.LogManager;

                class Test {
                    Logger logger0 = LogManager.getRootLogger();
                }
                """
            )
          )
        );
    }

    @Test
    void loggerGetEffectiveLevel() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;
                class Test {
                    static void method(Logger logger) {
                        logger.getEffectiveLevel();
                    }
                }
                """,
              """
                import org.apache.logging.log4j.Logger;
                class Test {
                    static void method(Logger logger) {
                        logger.getLevel();
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void priorityInfo() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;
                import org.apache.log4j.Priority;

                class Test {
                    void method(Logger logger) {
                        logger.log(Priority.INFO, "Hello world");
                    }
                }
                """,
              """
                import org.apache.logging.log4j.Logger;
                import org.apache.logging.log4j.Level;

                class Test {
                    void method(Logger logger) {
                        logger.log(Level.INFO, "Hello world");
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void loggerSetLevel() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Level;
                import org.apache.log4j.Logger;

                class Test {
                    void method(Logger logger) {
                        logger.setLevel(Level.INFO);
                    }
                }
                """,
              """
                import org.apache.logging.log4j.Level;
                import org.apache.logging.log4j.Logger;
                import org.apache.logging.log4j.core.config.Configurator;

                class Test {
                    void method(Logger logger) {
                        Configurator.setLevel(logger, Level.INFO);
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void isGreaterOrEqual() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Level;

                class Test {
                    boolean is = Level.ERROR.isGreaterOrEqual(Level.INFO);
                }
                """,
              """
                import org.apache.logging.log4j.Level;

                class Test {
                    boolean is = Level.ERROR.isMoreSpecificThan(Level.INFO);
                }
                """
            )
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/276")
    @Test
    void isEnabledForToIsEnabled() {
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
                            logger.info("Hello world");
                        }
                    }
                }
                """,
              """
                import org.apache.logging.log4j.Logger;
                import org.apache.logging.log4j.Level;

                class Test {
                    static void method(Logger logger) {
                        if (logger.isEnabled(Level.INFO)) {
                            logger.info("Hello world");
                        }
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void categoryGetInstance() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Category;
                class Test {
                    Category category = Category.getInstance(Test.class);
                }
                """,
              """
                import org.apache.logging.log4j.LogManager;
                import org.apache.logging.log4j.Logger;

                class Test {
                    Logger category = LogManager.getLogger(Test.class);
                }
                """
            )
          )
        );
    }

    @Issue("https://github.com/openrewrite/rewrite-logging-frameworks/issues/147")
    @Test
    void matchUnknownTypes() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.Logger;

                class Main {
                    private static final Logger LOGGER = Logger.getLogger(Main.class);

                    public static void main(String[] args) {
                        LOGGER.info("Hello world");
                    }
                }
                """,
              """
                import org.apache.logging.log4j.Logger;
                import org.apache.logging.log4j.LogManager;

                class Main {
                    private static final Logger LOGGER = LogManager.getLogger(Main.class);

                    public static void main(String[] args) {
                        LOGGER.info("Hello world");
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void mavenProjectDependenciesUpdated() {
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
                  import org.apache.logging.log4j.Logger;
                  import org.apache.logging.log4j.LogManager;

                  class Test {
                      Logger logger = LogManager.getLogger(Test.class);
                  }
                  """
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
                              <groupId>org.apache.httpcomponents</groupId>
                              <artifactId>httpclient</artifactId>
                              <version>4.5.13</version>
                          </dependency>
                          <dependency>
                              <groupId>log4j</groupId>
                              <artifactId>log4j</artifactId>
                              <version>1.2.17</version>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-log4j12</artifactId>
                              <version>1.7.36</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """,
                sourceSpecs -> sourceSpecs.after(after -> {
                    Matcher matcher = Pattern.compile("<version>(2\\.2\\d\\.\\d)</version>").matcher(after);
                    assertThat(matcher.find()).isTrue();
                    String version = matcher.group(1);
                    return """
                      <project>
                          <groupId>com.mycompany.app</groupId>
                          <artifactId>my-app</artifactId>
                          <version>1</version>
                          <dependencies>
                              <dependency>
                                  <groupId>org.apache.httpcomponents</groupId>
                                  <artifactId>httpclient</artifactId>
                                  <version>4.5.13</version>
                              </dependency>
                              <dependency>
                                  <groupId>org.apache.logging.log4j</groupId>
                                  <artifactId>log4j-api</artifactId>
                                  <version>%1$s</version>
                              </dependency>
                              <dependency>
                                  <groupId>org.apache.logging.log4j</groupId>
                                  <artifactId>log4j-core</artifactId>
                                  <version>%1$s</version>
                              </dependency>
                              <dependency>
                                  <groupId>org.apache.logging.log4j</groupId>
                                  <artifactId>log4j-slf4j-impl</artifactId>
                                  <version>%1$s</version>
                              </dependency>
                          </dependencies>
                      </project>
                      """.formatted(version);
                })
              )
            )
          )
        );
    }

    @Test
    void moduleDeclaringOnlyTheSlf4jBinding() {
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
                  import org.apache.logging.log4j.Logger;
                  import org.apache.logging.log4j.LogManager;

                  class Test {
                      Logger logger = LogManager.getLogger(Test.class);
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
                            <groupId>org.slf4j</groupId>
                            <artifactId>slf4j-log4j12</artifactId>
                            <version>1.7.36</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(pom -> assertThat(pom)
                .contains("<artifactId>log4j-slf4j-impl</artifactId>")
                .doesNotContain("<artifactId>slf4j-log4j12</artifactId>")
                .actual())
            )
          )
        );
    }

    @Test
    void mdcToThreadContext() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.MDC;

                import java.util.Hashtable;

                class Test {
                    void method(int id) {
                        MDC.put("user", "alice");
                        MDC.put("id", id);
                        Object user = MDC.get("user");
                        MDC.remove("user");
                        Hashtable context = MDC.getContext();
                        MDC.clear();
                    }
                }
                """,
              """
                import org.apache.logging.log4j.ThreadContext;

                import java.util.Map;

                class Test {
                    void method(int id) {
                        ThreadContext.put("user", "alice");
                        ThreadContext.put("id", String.valueOf(id));
                        Object user = ThreadContext.get("user");
                        ThreadContext.remove("user");
                        Map<String, String> context = ThreadContext.getContext();
                        ThreadContext.clearMap();
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void ndcToThreadContext() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.NDC;

                class Test {
                    void method() {
                        NDC.push("request");
                        String top = NDC.peek();
                        int depth = NDC.getDepth();
                        NDC.setMaxDepth(1);
                        NDC.pop();
                        NDC.clear();
                        NDC.remove();
                    }
                }
                """,
              """
                import org.apache.logging.log4j.ThreadContext;

                class Test {
                    void method() {
                        ThreadContext.push("request");
                        String top = ThreadContext.peek();
                        int depth = ThreadContext.getDepth();
                        ThreadContext.trim(1);
                        ThreadContext.pop();
                        ThreadContext.clearStack();
                        ThreadContext.clearStack();
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void logLogToStatusLogger() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.helpers.LogLog;

                class Test {
                    void method() {
                        LogLog.warn("warn");
                    }
                }
                """,
              """
                import org.apache.logging.log4j.status.StatusLogger;

                class Test {
                    void method() {
                        StatusLogger.getLogger().warn("warn");
                    }
                }
                """
            )
          )
        );
    }

    @Test
    void removeUnusedImport() {
        //language=java
        rewriteRun(
          log4j1Module(
            java(
              """
                import org.apache.log4j.ConsoleAppender;
                import org.apache.log4j.Logger;

                class Test {
                    Logger logger = Logger.getLogger(Test.class);
                }
                """,
              """
                import org.apache.logging.log4j.Logger;
                import org.apache.logging.log4j.LogManager;

                class Test {
                    Logger logger = LogManager.getLogger(Test.class);
                }
                """
            )
          )
        );
    }

    @Test
    void lombokLog4jToLog4j2() {
        rewriteRun(
          spec -> spec
            .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
              "log4j-1",
              "lombok-1.18.+",
              "slf4j-api-2"))
            .afterParser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
              "log4j-api-2.+",
              "log4j-core-2.+",
              "lombok-1.18.+",
              "slf4j-api-2")),
          log4j1Module(
            //language=java
            java(
              """
                import lombok.extern.log4j.Log4j;

                @Log4j
                class Test {
                }
                """,
              """
                import lombok.extern.log4j.Log4j2;

                @Log4j2
                class Test {
                }
                """
            ),
            // Only Log4j 1.x's own annotation changes
            //language=java
            java(
              """
                import lombok.extern.slf4j.Slf4j;

                @Slf4j
                class Other {
                }
                """
            )
          )
        );
    }
}
