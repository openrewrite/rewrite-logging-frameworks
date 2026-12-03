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

import static org.openrewrite.java.Assertions.mavenProject;
import static org.openrewrite.maven.Assertions.pomXml;

class PinRemovedLog4j2ModuleVersionsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.log4j.PinRemovedLog4j2ModuleVersions");
    }

    @DocumentExample
    @Test
    void mongodb2AndOsgiPinnedToLastRelease() {
        rewriteRun(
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
    void pinnedDespiteLog4jPropertyThatIsNoVersion() {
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
                      <log4j.retries>3</log4j.retries>
                  </properties>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-mongodb3</artifactId>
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
                      <log4j.version>2.17.2</log4j.version>
                      <log4j.retries>3</log4j.retries>
                  </properties>
                  <dependencies>
                      <dependency>
                          <groupId>org.apache.logging.log4j</groupId>
                          <artifactId>log4j-mongodb3</artifactId>
                          <version>2.23.1</version>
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
        void log4jOwnBuildKeepsItsModulesOnItsOwnVersion() {
            rewriteRun(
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
                                  <version>${revision}</version>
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
              mavenProject("app",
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
              )
            );
        }

        @Test
        void log4j3ManagedModulesAreNotDowngraded() {
            rewriteRun(
              mavenProject("bom",
                //language=xml
                pomXml(
                  """
                    <project>
                        <groupId>com.example</groupId>
                        <artifactId>bom</artifactId>
                        <version>1</version>
                        <packaging>pom</packaging>
                        <properties>
                            <Log4jVersion>3.0.0-beta2</Log4jVersion>
                        </properties>
                        <dependencyManagement>
                            <dependencies>
                                <dependency>
                                    <groupId>org.apache.logging.log4j</groupId>
                                    <artifactId>log4j-flume-ng</artifactId>
                                    <version>${Log4jVersion}</version>
                                </dependency>
                            </dependencies>
                        </dependencyManagement>
                    </project>
                    """
                )
              )
            );
        }
    }
}
