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
import org.openrewrite.kotlin.KotlinParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.logging.log4j.Log4j2ConfigAssertions.loadsInLog4j2;
import static org.openrewrite.kotlin.Assertions.kotlin;
import static org.openrewrite.properties.Assertions.properties;
import static org.openrewrite.xml.Assertions.xml;

class MigrateLog4j1ConfigurationTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.log4j.MigrateLog4j1Configuration")
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "log4j-1"))
          .afterParser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(),
            "log4j-1",
            "log4j-api-2.+",
            "log4j-core-2.+"));
    }

    @DocumentExample
    @Test
    void propertyConfiguratorPointsAtConvertedFile() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.PropertyConfigurator;

              class Main {
                  public static void main(String[] args) {
                      PropertyConfigurator.configure("conf/log4j.properties");
                  }
              }
              """,
            """
              import org.apache.logging.log4j.core.config.Configurator;

              import java.io.File;

              class Main {
                  public static void main(String[] args) {
                      Configurator.reconfigure(new File("conf/log4j2.properties").toURI());
                  }
              }
              """
          ),
          properties(
            """
              log4j.rootLogger=INFO, stdout
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
              log4j.appender.stdout.layout.ConversionPattern=%-5p %c - %m%n
              """,
            """
              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = %-5p %c - %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.stdout.ref = stdout
              """,
            spec -> spec.path("conf/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void domConfiguratorWithResourceUrl() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.xml.DOMConfigurator;

              class Main {
                  static void init() {
                      DOMConfigurator.configure(Main.class.getResource("/log4j.xml"));
                  }
              }
              """,
            """
              import org.apache.logging.log4j.core.config.Configurator;

              import java.net.URI;

              class Main {
                  static void init() {
                      Configurator.reconfigure(URI.create(Main.class.getResource("/log4j2.xml").toString()));
                  }
              }
              """
          ),
          xml(
            """
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/">
                  <root>
                      <level value="warn"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <Configuration>
                  <Loggers>
                      <Root level="WARN"/>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void configureAndWatchBecomesMonitorInterval() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.PropertyConfigurator;

              class Main {
                  static void init() {
                      PropertyConfigurator.configureAndWatch("log4j.properties", 30000);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.core.config.Configurator;

              import java.io.File;

              class Main {
                  static void init() {
                      Configurator.reconfigure(new File("log4j2.properties").toURI());
                  }
              }
              """
          ),
          properties(
            """
              log4j.rootLogger=INFO
              """,
            """
              monitorInterval = 30

              rootLogger.level = INFO
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void windowsPathAndWatchedConcatenation() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.PropertyConfigurator;

              class Main {
                  static void init(String dir) {
                      PropertyConfigurator.configure("conf\\\\log4j.properties");
                      PropertyConfigurator.configureAndWatch(dir + "/log4j.properties", 30000);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.core.config.Configurator;

              import java.io.File;

              class Main {
                  static void init(String dir) {
                      Configurator.reconfigure(new File("conf\\\\log4j2.properties").toURI());
                      Configurator.reconfigure(new File(dir + "/log4j2.properties").toURI());
                  }
              }
              """
          ),
          properties(
            """
              log4j.rootLogger=INFO
              """,
            """
              monitorInterval = 30

              rootLogger.level = INFO
              """,
            spec -> spec.path("conf/log4j.properties")
          )
        );
    }

    @Test
    void doConfigureWithLoggerRepository() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.LogManager;
              import org.apache.log4j.PropertyConfigurator;

              class Main {
                  static void init() {
                      new PropertyConfigurator().doConfigure("log4j.properties", LogManager.getLoggerRepository());
                  }
              }
              """,
            """
              import org.apache.logging.log4j.core.config.Configurator;

              import java.io.File;

              class Main {
                  static void init() {
                      Configurator.reconfigure(new File("log4j2.properties").toURI());
                  }
              }
              """
          ),
          properties(
            """
              log4j.rootLogger=INFO
              """,
            """
              rootLogger.level = INFO
              """,
            spec -> spec.path("log4j.properties")
          )
        );
    }

    @Test
    void basicConfigurator() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.BasicConfigurator;
              import org.apache.log4j.Level;
              import org.apache.log4j.Logger;

              class Main {
                  public static void main(String[] args) {
                      BasicConfigurator.configure();
                      Logger.getRootLogger().setLevel(Level.INFO);
                  }
              }
              """,
            """
              import org.apache.log4j.Level;
              import org.apache.log4j.Logger;
              import org.apache.logging.log4j.core.config.Configurator;
              import org.apache.logging.log4j.core.config.DefaultConfiguration;

              class Main {
                  public static void main(String[] args) {
                      Configurator.reconfigure(new DefaultConfiguration());
                      Configurator.setRootLevel(org.apache.logging.log4j.Level.DEBUG);
                      Logger.getRootLogger().setLevel(Level.INFO);
                  }
              }
              """
          )
        );
    }

    @Test
    void basicConfiguratorWithoutBlock() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.BasicConfigurator;

              class Main {
                  static void init(boolean console, String[] args) {
                      if (console) BasicConfigurator.configure();
                      else BasicConfigurator.configure();
                      for (String arg : args) BasicConfigurator.configure();
                      Runnable r = () -> BasicConfigurator.configure();
                  }
              }
              """,
            """
              import org.apache.logging.log4j.Level;
              import org.apache.logging.log4j.core.config.Configurator;
              import org.apache.logging.log4j.core.config.DefaultConfiguration;

              class Main {
                  static void init(boolean console, String[] args) {
                      if (console) {
                          Configurator.reconfigure(new DefaultConfiguration());
                          Configurator.setRootLevel(Level.DEBUG);
                      }
                      else {
                          Configurator.reconfigure(new DefaultConfiguration());
                          Configurator.setRootLevel(Level.DEBUG);
                      }
                      for (String arg : args) {
                          Configurator.reconfigure(new DefaultConfiguration());
                          Configurator.setRootLevel(Level.DEBUG);
                      }
                      Runnable r = () -> {
                          Configurator.reconfigure(new DefaultConfiguration());
                          Configurator.setRootLevel(Level.DEBUG);
                      };
                  }
              }
              """
          )
        );
    }

    @Test
    void pathKnownOnlyAtRunTime() {
        rewriteRun(
          java(
            """
              import org.apache.log4j.PropertyConfigurator;

              class Main {
                  static void init(String path) {
                      PropertyConfigurator.configure(path);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.core.config.Configurator;

              import java.io.File;

              class Main {
                  static void init(String path) {
                      Configurator.reconfigure(new File(path).toURI());
                  }
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void configurationBuiltInCode() {
            rewriteRun(
              java(
                """
                  import java.util.Properties;
                  import org.apache.log4j.PropertyConfigurator;

                  class Main {
                      static void init() {
                          Properties props = new Properties();
                          props.setProperty("log4j.rootLogger", "INFO");
                          PropertyConfigurator.configure(props);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void kotlinSource() {
            rewriteRun(
              spec -> spec.parser(KotlinParser.builder().classpathFromResources(new InMemoryExecutionContext(), "log4j-1")),
              kotlin(
                """
                  import org.apache.log4j.BasicConfigurator

                  fun init() {
                      BasicConfigurator.configure()
                  }
                  """
              )
            );
        }
    }
}
