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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.openrewrite.gradle.Assertions.buildGradle;
import static org.openrewrite.gradle.toolingapi.Assertions.withToolingApi;
import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.maven.Assertions.pomXml;

class UpgradeLog4J2DependencyVersionTest implements RewriteTest {

    // Newest Log4j 2.x at the time of writing is 2.26.1, so match any 2.26 or later 2.x release
    private static final String LATEST_2X = "2\\.(2[6-9]|[3-9]\\d|\\d{3,})\\.\\d+";

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.log4j.UpgradeLog4J2DependencyVersion");
    }

    @DocumentExample
    @Test
    void removedModulesNoLongerCapSharedVersionProperty() {
        rewriteRun(
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1</version>
                  <properties>
                      <log4j.version>2.17.2</log4j.version>
                  </properties>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-core</artifactId>
                          <version>${log4j.version}</version>
                      </dependency>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-slf4j18-impl</artifactId>
                          <version>${log4j.version}</version>
                      </dependency>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-mongodb3</artifactId>
                          <version>${log4j.version}</version>
                      </dependency>
                  </dependencies>
              </project>
              """,
            spec -> spec.after(after -> assertThat(after)
              .containsPattern("<log4j.version>" + LATEST_2X + "</log4j.version>")
              .containsPattern("<artifactId>log4j-slf4j2-impl</artifactId>\\s*<version>" + LATEST_2X + "</version>")
              .doesNotContain("log4j-slf4j18-impl")
              .containsPattern("<artifactId>log4j-mongodb3</artifactId>\\s*<version>2\\.23\\.1</version>")
              .actual())
          )
        );
    }

    @Test
    void removedModuleBelowLog4ShellFixNoLongerHoldsCoreBack() {
        rewriteRun(
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1</version>
                  <properties>
                      <log4j.version>2.5</log4j.version>
                  </properties>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-core</artifactId>
                          <version>${log4j.version}</version>
                      </dependency>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-nosql</artifactId>
                          <version>${log4j.version}</version>
                      </dependency>
                  </dependencies>
              </project>
              """,
            spec -> spec.after(after -> assertThat(after)
              .containsPattern("<log4j.version>" + LATEST_2X + "</log4j.version>")
              .containsPattern("<artifactId>log4j-nosql</artifactId>\\s*<version>2\\.9\\.1</version>")
              .actual())
          )
        );
    }

    @Test
    void slf4j18BindingRaisesSlf4jApiToVersionTwo() {
        rewriteRun(
          mavenProject("app",
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.example</groupId>
                    <artifactId>app</artifactId>
                    <version>1</version>
                    <dependencies>
                        <dependency>
                            <groupId>org.slf4j</groupId>
                            <artifactId>slf4j-api</artifactId>
                            <version>1.8.0-beta4</version>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.logging.log4j</groupId>
                            <artifactId>log4j-slf4j18-impl</artifactId>
                            <version>2.17.1</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(after -> assertThat(after)
                .containsPattern("<artifactId>slf4j-api</artifactId>\\s*<version>2\\.0\\.\\d+</version>")
                .containsPattern("<artifactId>log4j-slf4j2-impl</artifactId>\\s*<version>" + LATEST_2X + "</version>")
                .actual())
            )
          )
        );
    }

    @Test
    void slf4jApiLeftAloneWithoutSlf4j18Binding() {
        rewriteRun(
          mavenProject("app",
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.example</groupId>
                    <artifactId>app</artifactId>
                    <version>1</version>
                    <dependencies>
                        <dependency>
                            <groupId>org.slf4j</groupId>
                            <artifactId>slf4j-api</artifactId>
                            <version>1.7.36</version>
                        </dependency>
                        <dependency>
                            <groupId>org.apache.logging.log4j</groupId>
                            <artifactId>log4j-slf4j-impl</artifactId>
                            <version>2.17.1</version>
                        </dependency>
                    </dependencies>
                </project>
                """,
              spec -> spec.after(after -> assertThat(after)
                .contains("<version>1.7.36</version>")
                .containsPattern("<artifactId>log4j-slf4j-impl</artifactId>\\s*<version>" + LATEST_2X + "</version>")
                .actual())
            )
          )
        );
    }

    @Test
    void removedModuleManagedByImportedBomGetsExplicitVersion() {
        rewriteRun(
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1</version>
                  <properties>
                      <log4j2.version>2.16.0</log4j2.version>
                  </properties>
                  <dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-bom</artifactId>
                              <version>${log4j2.version}</version>
                              <type>pom</type>
                              <scope>import</scope>
                          </dependency>
                      </dependencies>
                  </dependencyManagement>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-core</artifactId>
                      </dependency>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-kubernetes</artifactId>
                      </dependency>
                  </dependencies>
              </project>
              """,
            spec -> spec.after(after -> assertThat(after)
              .containsPattern("<log4j2.version>" + LATEST_2X + "</log4j2.version>")
              .containsPattern("<artifactId>log4j-kubernetes</artifactId>\\s*<version>2\\.23\\.1</version>")
              .actual())
          )
        );
    }

    @Test
    void removedModuleInDependencyManagementPinnedToLastRelease() {
        rewriteRun(
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>bom</artifactId>
                  <version>1</version>
                  <packaging>pom</packaging>
                  <properties>
                      <version.log4j2>2.17.1</version.log4j2>
                  </properties>
                  <dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-core</artifactId>
                              <version>${version.log4j2}</version>
                          </dependency>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-mongodb3</artifactId>
                              <version>${version.log4j2}</version>
                          </dependency>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-liquibase</artifactId>
                              <version>${version.log4j2}</version>
                          </dependency>
                      </dependencies>
                  </dependencyManagement>
              </project>
              """,
            spec -> spec.after(after -> assertThat(after)
              .containsPattern("<version.log4j2>" + LATEST_2X + "</version.log4j2>")
              .containsPattern("<artifactId>log4j-mongodb3</artifactId>\\s*<version>2\\.23\\.1</version>")
              .containsPattern("<artifactId>log4j-liquibase</artifactId>\\s*<version>2\\.19\\.0</version>")
              .actual())
          )
        );
    }

    @Test
    void gradleRemovedModules() {
        rewriteRun(
          spec -> spec.beforeRecipe(withToolingApi()),
          //language=groovy
          buildGradle(
            """
              plugins { id 'java' }
              repositories { mavenCentral() }
              dependencies {
                  implementation 'org.apache.logging.log4j:log4j-core:2.17.2'
                  implementation 'org.apache.logging.log4j:log4j-slf4j18-impl:2.17.2'
                  implementation 'org.apache.logging.log4j:log4j-flume-ng:2.17.2'
              }
              """,
            spec -> spec.after(after -> assertThat(after)
              .containsPattern("org.apache.logging.log4j:log4j-core:" + LATEST_2X)
              .containsPattern("org.apache.logging.log4j:log4j-slf4j2-impl:" + LATEST_2X)
              .contains("org.apache.logging.log4j:log4j-flume-ng:2.23.1")
              .doesNotContain("log4j-slf4j18-impl")
              .actual())
          )
        );
    }

    @Test
    void removedModulesInChildDoNotCapParentProperty() {
        rewriteRun(
          // The parent's property is raised only once the child's modules are replaced, in the next cycle
          spec -> spec.expectedCyclesThatMakeChanges(2),
          mavenProject("parent",
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.example</groupId>
                    <artifactId>parent</artifactId>
                    <version>1</version>
                    <packaging>pom</packaging>
                    <modules>
                        <module>child</module>
                    </modules>
                    <properties>
                        <log4j.version>2.17.2</log4j.version>
                    </properties>
                </project>
                """,
              spec -> spec.after(after -> assertThat(after)
                .containsPattern("<log4j.version>" + LATEST_2X + "</log4j.version>")
                .actual())
            ),
            mavenProject("child",
              //language=xml
              pomXml(
                """
                  <project>
                      <parent>
                          <groupId>com.example</groupId>
                          <artifactId>parent</artifactId>
                          <version>1</version>
                      </parent>
                      <artifactId>child</artifactId>
                      <dependencies>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-core</artifactId>
                              <version>${log4j.version}</version>
                          </dependency>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-slf4j18-impl</artifactId>
                              <version>${log4j.version}</version>
                          </dependency>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-mongodb3</artifactId>
                              <version>${log4j.version}</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """,
                spec -> spec.after(after -> assertThat(after)
                  .containsPattern("<artifactId>log4j-slf4j2-impl</artifactId>\\s*<version>" + LATEST_2X + "</version>")
                  .containsPattern("<artifactId>log4j-mongodb3</artifactId>\\s*<version>2\\.23\\.1</version>")
                  .actual())
              )
            )
          )
        );
    }

    @Test
    void slf4jApiPropertyInParentRaisedForSlf4j18BindingInChild() {
        rewriteRun(
          // The parent's properties are raised only once the child's binding is replaced, in the next cycle
          spec -> spec.expectedCyclesThatMakeChanges(2),
          mavenProject("parent",
            //language=xml
            pomXml(
              """
                <project>
                    <groupId>com.example</groupId>
                    <artifactId>parent</artifactId>
                    <version>1</version>
                    <packaging>pom</packaging>
                    <modules>
                        <module>child</module>
                    </modules>
                    <properties>
                        <log4jVersion>2.17.1</log4jVersion>
                        <slf4jVersion>1.8.0-beta4</slf4jVersion>
                    </properties>
                </project>
                """,
              spec -> spec.after(after -> assertThat(after)
                .containsPattern("<log4jVersion>" + LATEST_2X + "</log4jVersion>")
                .containsPattern("<slf4jVersion>2\\.0\\.\\d+</slf4jVersion>")
                .actual())
            ),
            mavenProject("child",
              //language=xml
              pomXml(
                """
                  <project>
                      <parent>
                          <groupId>com.example</groupId>
                          <artifactId>parent</artifactId>
                          <version>1</version>
                      </parent>
                      <artifactId>child</artifactId>
                      <dependencies>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-core</artifactId>
                              <version>${log4jVersion}</version>
                          </dependency>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-slf4j18-impl</artifactId>
                              <version>${log4jVersion}</version>
                              <exclusions>
                                  <exclusion>
                                      <groupId>org.slf4j</groupId>
                                      <artifactId>slf4j-api</artifactId>
                                  </exclusion>
                              </exclusions>
                          </dependency>
                          <dependency>
                              <groupId>org.slf4j</groupId>
                              <artifactId>slf4j-api</artifactId>
                              <version>${slf4jVersion}</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """,
                spec -> spec.after(after -> assertThat(after)
                  .containsPattern("<artifactId>log4j-slf4j2-impl</artifactId>\\s*<version>" + LATEST_2X + "</version>")
                  .actual())
              )
            )
          )
        );
    }

    @Test
    void mongodb2AndOsgiPinnedToLastRelease() {
        rewriteRun(
          spec -> spec.recipe(new PinRemovedLog4j2ModuleVersions()),
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1</version>
                  <properties>
                      <log4j.version>2.13.0</log4j.version>
                  </properties>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-mongodb2</artifactId>
                          <version>${log4j.version}</version>
                      </dependency>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-osgi</artifactId>
                          <version>${log4j.version}</version>
                      </dependency>
                  </dependencies>
              </project>
              """,
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1</version>
                  <properties>
                      <log4j.version>2.13.0</log4j.version>
                  </properties>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-mongodb2</artifactId>
                          <version>2.13.3</version>
                      </dependency>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-osgi</artifactId>
                          <version>2.20.0</version>
                      </dependency>
                  </dependencies>
              </project>
              """
          )
        );
    }

    @Test
    void versionAddedAfterArtifactIdOfScopedDependency() {
        rewriteRun(
          spec -> spec.recipe(new PinRemovedLog4j2ModuleVersions()),
          //language=xml
          pomXml(
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1</version>
                  <dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-bom</artifactId>
                              <version>2.16.0</version>
                              <type>pom</type>
                              <scope>import</scope>
                          </dependency>
                      </dependencies>
                  </dependencyManagement>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-kubernetes</artifactId>
                          <scope>runtime</scope>
                      </dependency>
                  </dependencies>
              </project>
              """,
            """
              <project>
                  <groupId>com.example</groupId>
                  <artifactId>app</artifactId>
                  <version>1</version>
                  <dependencyManagement>
                      <dependencies>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-bom</artifactId>
                              <version>2.16.0</version>
                              <type>pom</type>
                              <scope>import</scope>
                          </dependency>
                      </dependencies>
                  </dependencyManagement>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-kubernetes</artifactId>
                          <version>2.23.1</version>
                          <scope>runtime</scope>
                      </dependency>
                  </dependencies>
              </project>
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void log4jOwnBuildKeepsItsModulesOnProjectVersion() {
            rewriteRun(
              spec -> spec.recipe(new PinRemovedLog4j2ModuleVersions()),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>org.apache.logging.log4j</groupId>
                      <artifactId>log4j-bom</artifactId>
                      <version>2.17.2</version>
                      <packaging>pom</packaging>
                      <dependencyManagement>
                          <dependencies>
                              <dependency>
                                  <groupId>org.apache.logging.log4j</groupId>
                                  <artifactId>log4j-flume-ng</artifactId>
                                  <version>${project.version}</version>
                              </dependency>
                              <dependency>
                                  <groupId>org.apache.logging.log4j</groupId>
                                  <artifactId>log4j-liquibase</artifactId>
                                  <version>${project.version}</version>
                              </dependency>
                          </dependencies>
                      </dependencyManagement>
                  </project>
                  """
              )
            );
        }

        @Test
        void log4j3ModulesAreNotDowngraded() {
            rewriteRun(
              spec -> spec.recipe(new PinRemovedLog4j2ModuleVersions()),
              //language=xml
              pomXml(
                """
                  <project>
                      <groupId>com.example</groupId>
                      <artifactId>app</artifactId>
                      <version>1</version>
                      <properties>
                          <log4j.version>3.0.0-beta2</log4j.version>
                      </properties>
                      <dependencies>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-kubernetes</artifactId>
                              <version>3.0.0-beta2</version>
                          </dependency>
                          <dependency>
                              <groupId>org.apache.logging.log4j</groupId>
                              <artifactId>log4j-flume-ng</artifactId>
                              <version>${log4j.version}</version>
                          </dependency>
                      </dependencies>
                  </project>
                  """
              )
            );
        }
    }
}
