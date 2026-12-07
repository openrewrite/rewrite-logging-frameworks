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

import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeQualityValidation;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;
import org.openrewrite.test.SourceSpecs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.java.Assertions.*;
import static org.openrewrite.maven.Assertions.pomXml;

class UpgradeLog4j2Test implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.log4j.UpgradeLog4j2")
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
            "log4j-api-2", "slf4j-api-2", "lombok-1.18.+"));
    }

    @DocumentExample
    @Test
    void onlyUpgradesProjectAlreadyOnLog4j2() {
        rewriteRun(
          mavenProject("project",
            srcMainJava(
              // Neither parameterized nor moved to `@Log4j2`, as the Log4j 1.x migration would
              //language=java
              java(
                """
                  import org.apache.logging.log4j.LogManager;
                  import org.apache.logging.log4j.Logger;

                  class Library {
                      private static final Logger LOG = LogManager.getLogger(Library.class);

                      void greet(String name) {
                          LOG.info("Hello " + name);
                      }
                  }
                  """
              ),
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
            // ZooKeeper 3.4 brings in `log4j:log4j` transitively, which does not make this a Log4j 1.x project
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.logging.log4j</groupId>
                            <artifactId>log4j-api</artifactId>
                            <version>2.17.2</version>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.zookeeper</groupId>
                            <artifactId>zookeeper</artifactId>
                            <version>3.4.14</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(pom -> assertThat(pom)
                .containsPattern("<artifactId>log4j-api</artifactId>\\s*<version>2\\.(2[6-9]|[3-9]\\d)\\.\\d+</version>")
                .doesNotContain("log4j-core")
                .contains("<artifactId>zookeeper</artifactId>")
                .actual())
            )
          )
        );
    }

    @Test
    void moduleGettingLog4j1FromAnotherModule() {
        rewriteRun(
          spec -> log4j1Parser(spec),
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>parent</artifactId>
                  <version>1</version>
                  <packaging>pom</packaging>
                  <modules>
                      <module>core</module>
                      <module>app</module>
                  </modules>
              </project>
              """
          ),
          mavenProject("core",
            //language=xml
            pomXml(
              """
                <project>
                    <parent>
                        <groupId>com.example</groupId>
                        <artifactId>parent</artifactId>
                        <version>1</version>
                    </parent>
                    <artifactId>core</artifactId>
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
            srcMainJava(log4j1Logger("Core"))
          ),
          // Declares no Log4j itself, but loses Log4j 1.x along with `core`, so it is migrated too
          mavenProject("app",
            //language=xml
            pomXml(
              """
                <project>
                    <parent>
                        <groupId>com.example</groupId>
                        <artifactId>parent</artifactId>
                        <version>1</version>
                    </parent>
                    <artifactId>app</artifactId>
                    <dependencies>
                        <dependency>
                            <groupId>com.example</groupId>
                            <artifactId>core</artifactId>
                            <version>1</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(pom -> assertThat(pom).contains("<artifactId>log4j-api</artifactId>").actual())
            ),
            srcMainJava(log4j1Logger("App"))
          )
        );
    }

    @Test
    void log4j1DeclaredInParent() {
        rewriteRun(
          spec -> log4j1Parser(spec),
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>parent</artifactId>
                  <version>1</version>
                  <packaging>pom</packaging>
                  <modules>
                      <module>app</module>
                  </modules>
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
          mavenProject("app",
            //language=xml
            pomXml(
              """
                <project>
                    <parent>
                        <groupId>com.example</groupId>
                        <artifactId>parent</artifactId>
                        <version>1</version>
                    </parent>
                    <artifactId>app</artifactId>
                </project>
                """,
              spec -> spec.after(pom -> assertThat(pom).contains("<artifactId>log4j-api</artifactId>").actual())
            ),
            srcMainJava(log4j1Logger("App"))
          )
        );
    }

    @Test
    void gradleProjectDeclaringLog4j1() {
        rewriteRun(
          spec -> log4j1Parser(spec).beforeRecipe(withToolingApi()),
          mavenProject("app",
            //language=groovy
            buildGradle(
              """
                plugins { id 'java' }
                repositories { mavenCentral() }
                dependencies {
                    implementation 'log4j:log4j:1.2.17'
                }
                """,
              spec -> spec.after(after -> assertThat(after)
                .contains("org.apache.logging.log4j:log4j-api:")
                .doesNotContain("log4j:log4j:1.2.17")
                .actual())
            ),
            srcMainJava(log4j1Logger("App"))
          )
        );
    }

    @Test
    void log4j1CodeOnTransitiveLog4j1() {
        rewriteRun(
          spec -> log4j1Parser(spec),
          mavenProject("project",
            srcMainJava(log4j1Logger("Library")),
            // Declares no Log4j 1.x, but its code compiles against the Log4j 1.x that ZooKeeper 3.4 brings in
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.mycompany.app</groupId>
                    <artifactId>my-app</artifactId>
                    <version>1</version>
                    <dependencies>
                        <dependency>
                            <groupId>org.apache.zookeeper</groupId>
                            <artifactId>zookeeper</artifactId>
                            <version>3.4.14</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(pom -> assertThat(pom)
                .contains("<artifactId>log4j-api</artifactId>")
                .contains("<artifactId>zookeeper</artifactId>")
                .actual())
            )
          )
        );
    }

    @Test
    void log4j1CodeOnLog4jOverSlf4j() {
        rewriteRun(
          spec -> log4j1Parser(spec),
          mavenProject("project",
            srcMainJava(
              // Its Log4j 1.x API calls go to SLF4J, so moving them to Log4j 2.x would change the logging backend
              //language=java
              java(
                """
                  import org.apache.log4j.Logger;

                  class Library {
                      Logger logger = Logger.getLogger(Library.class);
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
                            <groupId>org.apache.zookeeper</groupId>
                            <artifactId>zookeeper</artifactId>
                            <version>3.4.14</version>
                        </dependency>
                        <dependency>
                            <groupId>org.slf4j</groupId>
                            <artifactId>log4j-over-slf4j</artifactId>
                            <version>1.7.36</version>
                        </dependency>
                    </dependencies>
                </project>
                """
            )
          )
        );
    }

    @Test
    void repositoryDeclaringLog4j1ApiClasses() {
        rewriteRun(
          spec -> log4j1Parser(spec),
          mavenProject("project",
            srcMainJava(
              // A Log4j 1.x implementation or bridge, such as Log4j 2.x's own `log4j-1.2-api`
              //language=java
              java(
                """
                  package org.apache.log4j;

                  public class Bridge {
                  }
                  """
              ),
              //language=java
              java(
                """
                  import org.apache.log4j.Logger;

                  class Library {
                      Logger logger = Logger.getLogger(Library.class);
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
                """
            )
          )
        );
    }

    private static RecipeSpec log4j1Parser(RecipeSpec spec) {
        return spec
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "log4j-1"))
          .afterParser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
            "log4j-1", "log4j-api-2.+", "log4j-core-2.+"))
          // The migrated calls keep Log4j 1's method types
          .recipeQualityValidation(RecipeQualityValidation.builder().parserTypedTrees(false).build());
    }

    private static SourceSpecs log4j1Logger(String className) {
        //language=java
        return java(
          """
            import org.apache.log4j.Logger;

            class %1$s {
                Logger logger = Logger.getLogger(%1$s.class);
            }
            """.formatted(className),
          """
            import org.apache.logging.log4j.Logger;
            import org.apache.logging.log4j.LogManager;

            class %1$s {
                Logger logger = LogManager.getLogger(%1$s.class);
            }
            """.formatted(className)
        );
    }
}
