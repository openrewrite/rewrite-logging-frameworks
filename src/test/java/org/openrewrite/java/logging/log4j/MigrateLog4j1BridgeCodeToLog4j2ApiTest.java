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
import org.openrewrite.test.RecipeQualityValidation;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpecs;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.java.Assertions.srcMainJava;
import static org.openrewrite.maven.Assertions.pomXml;

class MigrateLog4j1BridgeCodeToLog4j2ApiTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.log4j.MigrateLog4j1BridgeCodeToLog4j2Api")
          // Log4j 1.x stands in for the bridge, which has the same API
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "log4j-1", "lombok-1.18.+"))
          .afterParser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
            "log4j-1", "log4j-api-2.+", "log4j-core-2.+", "lombok-1.18.+", "slf4j-api-2"))
          // The migrated calls keep Log4j 1's method types
          .recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build());
    }

    private static SourceSpecs pom(String dependencies) {
        //language=xml
        return pomXml(
          """
            <project>
                <groupId>com.mycompany.app</groupId>
                <artifactId>my-app</artifactId>
                <version>1</version>
                <dependencies>
            %s
                </dependencies>
            </project>
            """.formatted(dependencies)
        );
    }

    private static final String BRIDGE = """
              <dependency>
                  <groupId>org.apache.logging.log4j</groupId>
                  <artifactId>log4j-1.2-api</artifactId>
                  <version>2.17.1</version>
              </dependency>""";

    private static final String LOG4J_CORE = """

              <dependency>
                  <groupId>org.apache.logging.log4j</groupId>
                  <artifactId>log4j-core</artifactId>
                  <version>2.17.1</version>
              </dependency>""";

    //language=java
    private static final String SET_LEVEL = """
      import org.apache.log4j.Level;
      import org.apache.log4j.Logger;

      class Test {
          void method(Logger logger) {
              logger.setLevel(Level.DEBUG);
          }
      }
      """;

    //language=java
    private static final String LOG4J1_LOGGER = """
      import org.apache.log4j.Logger;

      class Test {
          Logger logger = Logger.getLogger(Test.class);
      }
      """;

    @DocumentExample
    @Test
    void migrateCodeAndKeepBridge() {
        rewriteRun(
          mavenProject("project",
            srcMainJava(
              java(
                LOG4J1_LOGGER,
                //language=java
                """
                  import org.apache.logging.log4j.Logger;
                  import org.apache.logging.log4j.LogManager;

                  class Test {
                      Logger logger = LogManager.getLogger(Test.class);
                  }
                  """
              )
            ),
            pom(BRIDGE)
          )
        );
    }

    @Test
    void setLevelWithLog4jCore() {
        rewriteRun(
          mavenProject("project",
            srcMainJava(
              java(
                SET_LEVEL,
                //language=java
                """
                  import org.apache.logging.log4j.Level;
                  import org.apache.logging.log4j.Logger;
                  import org.apache.logging.log4j.core.config.Configurator;

                  class Test {
                      void method(Logger logger) {
                          Configurator.setLevel(logger, Level.DEBUG);
                      }
                  }
                  """
              )
            ),
            pom(BRIDGE + LOG4J_CORE)
          )
        );
    }

    @Test
    void lombokLog4jToLog4j2() {
        rewriteRun(
          mavenProject("project",
            srcMainJava(
              java(
                LOG4J1_LOGGER,
                //language=java
                """
                  import org.apache.logging.log4j.Logger;
                  import org.apache.logging.log4j.LogManager;

                  class Test {
                      Logger logger = LogManager.getLogger(Test.class);
                  }
                  """
              ),
              //language=java
              java(
                """
                  import lombok.extern.log4j.Log4j;

                  @Log4j
                  class WithLombok {
                  }
                  """,
                """
                  import lombok.extern.log4j.Log4j2;

                  @Log4j2
                  class WithLombok {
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
            ),
            pom(BRIDGE)
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void withoutBridge() {
            rewriteRun(
              mavenProject("project",
                srcMainJava(java(LOG4J1_LOGGER)),
                pom("""
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-api</artifactId>
                              <version>2.17.1</version>
                          </dependency>""")
              )
            );
        }

        @Test
        void bridgeAlongsideLog4j1() {
            rewriteRun(
              mavenProject("project",
                srcMainJava(java(LOG4J1_LOGGER)),
                pom(BRIDGE + """

                          <dependency>
                              <groupId>log4j</groupId>
                              <artifactId>log4j</artifactId>
                              <version>1.2.17</version>
                          </dependency>""")
              )
            );
        }
    }
}
