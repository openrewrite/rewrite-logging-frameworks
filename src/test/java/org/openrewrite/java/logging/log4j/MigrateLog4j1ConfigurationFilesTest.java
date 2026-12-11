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
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;
import static org.openrewrite.java.logging.log4j.Log4j2ConfigAssertions.loadsInLog4j2;
import static org.openrewrite.properties.Assertions.properties;
import static org.openrewrite.xml.Assertions.xml;

class MigrateLog4j1ConfigurationFilesTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipe(new MigrateLog4j1ConfigurationFiles());
    }

    @DocumentExample
    @Test
    void consoleAndRollingFile() {
        rewriteRun(
          properties(
            """
              # Licensed to the Apache Software Foundation

              # Root logger option
              log4j.rootLogger=INFO, stdout, file

              # Direct log messages to stdout
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.Target=System.out
              log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
              log4j.appender.stdout.layout.ConversionPattern=%d{yyyy-MM-dd HH:mm:ss} %-5p %c{1}:%L - %m%n

              # Direct log messages to a log file
              log4j.appender.file=org.apache.log4j.RollingFileAppender
              log4j.appender.file.File=${java.io.tmpdir}/app.log
              log4j.appender.file.MaxFileSize=10MB
              log4j.appender.file.MaxBackupIndex=10
              log4j.appender.file.Threshold=WARN
              log4j.appender.file.layout=org.apache.log4j.PatternLayout
              log4j.appender.file.layout.ConversionPattern=%d %-5p [%t] %c - %m%n

              log4j.logger.org.hibernate=WARN
              log4j.logger.com.example.audit=DEBUG, file
              log4j.additivity.com.example.audit=false
              """,
            """
              # Licensed to the Apache Software Foundation

              # Direct log messages to stdout
              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = %d{yyyy-MM-dd HH:mm:ss} %-5p %c{1}:%L - %m%n

              # Direct log messages to a log file
              appender.file.type = RollingFile
              appender.file.name = file
              appender.file.fileName = ${sys:java.io.tmpdir}/app.log
              appender.file.filePattern = ${sys:java.io.tmpdir}/app.log.%i
              appender.file.policies.type = Policies
              appender.file.policies.size.type = SizeBasedTriggeringPolicy
              appender.file.policies.size.size = 10MB
              appender.file.strategy.type = DefaultRolloverStrategy
              appender.file.strategy.max = 10
              appender.file.strategy.fileIndex = min
              appender.file.layout.type = PatternLayout
              appender.file.layout.pattern = %d %-5p [%t] %c - %m%n
              appender.file.filter.threshold.type = ThresholdFilter
              appender.file.filter.threshold.level = WARN

              # Root logger option
              rootLogger.level = INFO
              rootLogger.appenderRef.stdout.ref = stdout
              rootLogger.appenderRef.file.ref = file

              logger.org_hibernate.name = org.hibernate
              logger.org_hibernate.level = WARN

              logger.com_example_audit.name = com.example.audit
              logger.com_example_audit.level = DEBUG
              logger.com_example_audit.additivity = false
              logger.com_example_audit.appenderRef.file.ref = file
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void xmlConfiguration() {
        rewriteRun(
          xml(
            """
              <?xml version="1.0" encoding="UTF-8" ?>
              <!DOCTYPE log4j:configuration SYSTEM "log4j.dtd">
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/" threshold="debug">
                  <appender name="console" class="org.apache.log4j.ConsoleAppender">
                      <param name="Target" value="system.err"/>
                      <layout class="org.apache.log4j.PatternLayout">
                          <param name="ConversionPattern" value="%d{ISO8601} %-5p [%c] %m%n"/>
                      </layout>
                      <filter class="org.apache.log4j.varia.LevelRangeFilter">
                          <param name="LevelMin" value="INFO"/>
                          <param name="LevelMax" value="ERROR"/>
                          <param name="AcceptOnMatch" value="true"/>
                      </filter>
                  </appender>
                  <appender name="daily" class="org.apache.log4j.DailyRollingFileAppender">
                      <param name="File" value="${java.io.tmpdir}/daily.log"/>
                      <param name="DatePattern" value="'.'yyyy-MM-dd"/>
                      <param name="Threshold" value="INFO"/>
                      <layout class="org.apache.log4j.SimpleLayout"/>
                      <filter class="org.apache.log4j.varia.StringMatchFilter">
                          <param name="StringToMatch" value="secret"/>
                          <param name="AcceptOnMatch" value="false"/>
                      </filter>
                  </appender>
                  <appender name="async" class="org.apache.log4j.AsyncAppender">
                      <param name="BufferSize" value="512"/>
                      <appender-ref ref="daily"/>
                  </appender>
                  <appender name="custom" class="com.example.CustomAppender">
                      <param name="Url" value="http://example.com"/>
                  </appender>
                  <!-- Spring -->
                  <logger name="org.springframework" additivity="false">
                      <level value="warn"/>
                      <appender-ref ref="console"/>
                      <appender-ref ref="custom"/>
                  </logger>
                  <root>
                      <priority value="info"/>
                      <appender-ref ref="console"/>
                      <appender-ref ref="async"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8" ?>
              <Configuration>
                  <ThresholdFilter level="DEBUG"/>
                  <Appenders>
                      <Console name="console" target="SYSTEM_ERR">
                          <PatternLayout pattern="%d{DEFAULT} %-5p [%c] %m%n"/>
                          <LevelRangeFilter minLevel="ERROR" maxLevel="INFO" onMatch="ACCEPT" onMismatch="DENY"/>
                      </Console>
                      <RollingFile name="daily" fileName="${sys:java.io.tmpdir}/daily.log" filePattern="${sys:java.io.tmpdir}/daily.log.%d{yyyy-MM-dd}">
                          <Policies>
                              <TimeBasedTriggeringPolicy modulate="true"/>
                          </Policies>
                          <PatternLayout pattern="%p - %m%n"/>
                          <Filters>
                              <ThresholdFilter level="INFO"/>
                              <StringMatchFilter text="secret" onMatch="DENY" onMismatch="NEUTRAL"/>
                          </Filters>
                      </RollingFile>
                      <Async name="async" bufferSize="512">
                          <AppenderRef ref="daily"/>
                      </Async>
                      <!-- TODO Migrate to Log4j 2: The appender class com.example.CustomAppender is not a Log4j 2 plugin; port it to Log4j 2 by hand
                      <appender name="custom" class="com.example.CustomAppender">
                          <param name="Url" value="http://example.com"/>
                      </appender>
                      -->
                  </Appenders>
                  <Loggers>
                      <!-- Spring -->
                      <Logger name="org.springframework" level="WARN" additivity="false">
                          <AppenderRef ref="console"/>
                      </Logger>
                      <Root level="INFO">
                          <AppenderRef ref="console"/>
                          <AppenderRef ref="async"/>
                      </Root>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void dailyRollingFileWithVariablesAndThreshold() {
        rewriteRun(
          properties(
            """
              log.dir=${java.io.tmpdir}/logs
              log4j.debug=true
              log4j.threshold=DEBUG
              log4j.rootCategory=, daily, plain

              log4j.appender.daily=org.apache.log4j.DailyRollingFileAppender
              log4j.appender.daily.File=${log.dir}/daily.log
              log4j.appender.daily.DatePattern='.'yyyy-MM-dd-HH'.log'
              log4j.appender.daily.Encoding=UTF-8
              log4j.appender.daily.Threshold=INFO
              log4j.appender.daily.layout=org.apache.log4j.TTCCLayout
              log4j.appender.daily.filter.1=org.apache.log4j.varia.LevelMatchFilter
              log4j.appender.daily.filter.1.LevelToMatch=WARN
              log4j.appender.daily.filter.1.AcceptOnMatch=false

              log4j.appender.plain=org.apache.log4j.FileAppender
              log4j.appender.plain.File=${log.dir}/plain.log
              log4j.appender.plain.Append=false
              log4j.appender.plain.BufferedIO=true
              log4j.appender.plain.layout=org.apache.log4j.HTMLLayout
              log4j.appender.plain.layout.Title=Application log
              log4j.appender.plain.filter.a=org.apache.log4j.varia.LevelMatchFilter
              log4j.appender.plain.filter.a.LevelToMatch=ERROR
              log4j.appender.plain.filter.b=org.apache.log4j.varia.DenyAllFilter
              """,
            """
              status = debug
              property.log.dir = ${sys:java.io.tmpdir}/logs
              filter.threshold.type = ThresholdFilter
              filter.threshold.level = DEBUG

              appender.daily.type = RollingFile
              appender.daily.name = daily
              appender.daily.fileName = ${sys:log.dir}/daily.log
              appender.daily.filePattern = ${sys:log.dir}/daily.log.%d{yyyy-MM-dd-HH}.log
              appender.daily.policies.type = Policies
              appender.daily.policies.time.type = TimeBasedTriggeringPolicy
              appender.daily.policies.time.modulate = true
              appender.daily.layout.type = PatternLayout
              appender.daily.layout.pattern = [%t] %p %c %notEmpty{%x }- %m%n
              appender.daily.layout.charset = UTF-8
              appender.daily.filter.1.type = LevelMatchFilter
              appender.daily.filter.1.level = WARN
              appender.daily.filter.1.onMatch = DENY
              appender.daily.filter.1.onMismatch = NEUTRAL

              appender.plain.type = File
              appender.plain.name = plain
              appender.plain.fileName = ${sys:log.dir}/plain.log
              appender.plain.append = false
              appender.plain.bufferedIo = true
              appender.plain.immediateFlush = false
              appender.plain.layout.type = HtmlLayout
              appender.plain.layout.title = Application log
              appender.plain.filter.a.type = LevelMatchFilter
              appender.plain.filter.a.level = ERROR
              appender.plain.filter.a.onMatch = ACCEPT
              appender.plain.filter.a.onMismatch = DENY

              rootLogger.level = DEBUG
              rootLogger.appenderRef.daily.ref = daily
              rootLogger.appenderRef.daily.level = INFO
              rootLogger.appenderRef.plain.ref = plain
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void unsupportedSettingsBecomeTodoComments() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=WARN, stdout, socket, missing
              log4j.renderer.com.example.Order=com.example.OrderRenderer

              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.xml.XMLLayout
              log4j.appender.stdout.layout.LocationInfo=true
              log4j.appender.stdout.errorhandler=org.apache.log4j.varia.FallbackErrorHandler

              # Sends events to a Log4j 1 SocketServer
              log4j.appender.socket=org.apache.log4j.net.SocketAppender
              log4j.appender.socket.RemoteHost=localhost
              log4j.appender.socket.Port=4560
              """,
            """
              # TODO Migrate to Log4j 2: Log4j 2 has no renderers; format the object in a Message or layout instead
              # log4j.renderer.com.example.Order=com.example.OrderRenderer
              # TODO Migrate to Log4j 2: A logger refers to the appender missing, which is not declared

              # TODO Migrate to Log4j 2: Log4j 2 Core has no equivalent of Log4j 1's XMLLayout; the appender uses Log4j 2's default layout until one is chosen
              # log4j.appender.stdout.layout=org.apache.log4j.xml.XMLLayout
              # log4j.appender.stdout.layout.LocationInfo=true
              # TODO Migrate to Log4j 2: Log4j 2 has no counterpart of the errorhandler of org.apache.log4j.ConsoleAppender
              # log4j.appender.stdout.errorhandler=org.apache.log4j.varia.FallbackErrorHandler
              appender.stdout.type = Console
              appender.stdout.name = stdout

              # Sends events to a Log4j 1 SocketServer
              # TODO Migrate to Log4j 2: The Log4j 1 appender org.apache.log4j.net.SocketAppender is not converted; configure its Log4j 2 counterpart by hand
              # log4j.appender.socket=org.apache.log4j.net.SocketAppender
              # log4j.appender.socket.RemoteHost=localhost
              # log4j.appender.socket.Port=4560

              rootLogger.level = WARN
              rootLogger.appenderRef.stdout.ref = stdout
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void appenderNoLoggerRefersToIsCommented() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, stdout
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.SimpleLayout
              log4j.appender.R=org.apache.log4j.RollingFileAppender
              log4j.appender.R.File=example.log
              log4j.appender.R.layout=org.apache.log4j.PatternLayout
              log4j.appender.R.layout.ConversionPattern=%p %t %c - %m%n
              """,
            """
              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = %p - %m%n

              # No logger refers to this appender, so Log4j 1 never created it. Remove the comments to use it.
              # appender.R.type = RollingFile
              # appender.R.name = R
              # appender.R.fileName = example.log
              # appender.R.filePattern = example.log.%i
              # appender.R.policies.type = Policies
              # appender.R.policies.size.type = SizeBasedTriggeringPolicy
              # appender.R.policies.size.size = 10 MB
              # appender.R.strategy.type = DefaultRolloverStrategy
              # appender.R.strategy.max = 1
              # appender.R.strategy.fileIndex = min
              # appender.R.layout.type = PatternLayout
              # appender.R.layout.pattern = %p %t %c - %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.stdout.ref = stdout
              """,
            spec -> spec.path("src/test/resources/log4j-test.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void configureAndWatchBecomesMonitorInterval() {
        rewriteRun(
          spec -> spec.parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "log4j-1")),
          java(
            """
              import org.apache.log4j.PropertyConfigurator;

              class Main {
                  static void init(String dir) {
                      PropertyConfigurator.configureAndWatch(dir + "/log4j.properties", 30000);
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
            spec -> spec.path("conf/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void xmlCommentsCategoriesAndUnsupportedElements() {
        rewriteRun(
          xml(
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <!--
                Logging for the application
              -->
              <!DOCTYPE log4j:configuration SYSTEM "log4j.dtd">
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/" debug="true">
                  <appender name="CONSOLE" class="org.apache.log4j.ConsoleAppender">
                      <layout class="org.apache.log4j.PatternLayout">
                          <param name="ConversionPattern" value="%d &lt;%t&gt; %-5p %c{2} %x - %m%n"/>
                      </layout>
                  </appender>
                  <category name="com.example" additivity="true">
                      <priority value="debug"/>
                  </category>
                  <logger name="com.example.custom">
                      <level value="trace" class="com.example.MyLevel"/>
                  </logger>
                  <renderer renderedClass="com.example.Order" renderingClass="com.example.OrderRenderer"/>
                  <root>
                      <appender-ref ref="CONSOLE"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <!-- Logging for the application -->
              <Configuration status="debug">
                  <!-- TODO Migrate to Log4j 2: Log4j 2 has no renderers; format the object in a Message or layout instead
                  <renderer renderedClass="com.example.Order" renderingClass="com.example.OrderRenderer"/>
                  -->
                  <Appenders>
                      <Console name="CONSOLE">
                          <PatternLayout pattern="%d &lt;%t&gt; %-5p %c{2} %notEmpty{%x} - %m%n"/>
                      </Console>
                  </Appenders>
                  <Loggers>
                      <Logger name="com.example" level="DEBUG"/>
                      <!-- TODO Migrate to Log4j 2: Log4j 2 has no counterpart of the custom level class com.example.MyLevel
                      <level value="trace" class="com.example.MyLevel"/>
                      -->
                      <Logger name="com.example.custom"/>
                      <Root level="DEBUG">
                          <AppenderRef ref="CONSOLE"/>
                      </Root>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void rootLoggerFromVariable() {
        rewriteRun(
          properties(
            """
              zookeeper.root.logger=INFO, CONSOLE
              zookeeper.log.dir=${java.io.tmpdir}
              log4j.rootLogger=${zookeeper.root.logger}, EventCounter
              log4j.appender.EventCounter=org.apache.hadoop.metrics.jvm.EventCounter

              log4j.appender.CONSOLE=org.apache.log4j.ConsoleAppender
              log4j.appender.CONSOLE.layout=org.apache.log4j.PatternLayout
              log4j.appender.CONSOLE.layout.ConversionPattern=%d{ISO8601} - %-5p [%t:%C{1}@%L] - %m%n

              log4j.appender.ROLLINGFILE=org.apache.log4j.RollingFileAppender
              log4j.appender.ROLLINGFILE.File=${zookeeper.log.dir}/zookeeper.log
              log4j.appender.ROLLINGFILE.MaxFileSize=10MB
              log4j.appender.ROLLINGFILE.layout=org.apache.log4j.PatternLayout
              log4j.appender.ROLLINGFILE.layout.ConversionPattern=%d{ISO8601} - %-5p [%t:%C{1}@%L] - %m%n
              """,
            """
              property.zookeeper.root.logger = INFO, CONSOLE
              property.zookeeper.log.dir = ${sys:java.io.tmpdir}

              # TODO Migrate to Log4j 2: The appender class org.apache.hadoop.metrics.jvm.EventCounter is not a Log4j 2 plugin; port it to Log4j 2 by hand
              # log4j.appender.EventCounter=org.apache.hadoop.metrics.jvm.EventCounter

              appender.CONSOLE.type = Console
              appender.CONSOLE.name = CONSOLE
              appender.CONSOLE.layout.type = PatternLayout
              appender.CONSOLE.layout.pattern = %d{DEFAULT} - %-5p [%t:%C{1}@%L] - %m%n

              appender.ROLLINGFILE.type = RollingFile
              appender.ROLLINGFILE.name = ROLLINGFILE
              appender.ROLLINGFILE.fileName = ${sys:zookeeper.log.dir}/zookeeper.log
              appender.ROLLINGFILE.filePattern = ${sys:zookeeper.log.dir}/zookeeper.log.%i
              appender.ROLLINGFILE.createOnDemand = true
              appender.ROLLINGFILE.policies.type = Policies
              appender.ROLLINGFILE.policies.size.type = SizeBasedTriggeringPolicy
              appender.ROLLINGFILE.policies.size.size = 10MB
              appender.ROLLINGFILE.strategy.type = DefaultRolloverStrategy
              appender.ROLLINGFILE.strategy.max = 1
              appender.ROLLINGFILE.strategy.fileIndex = min
              appender.ROLLINGFILE.layout.type = PatternLayout
              appender.ROLLINGFILE.layout.pattern = %d{DEFAULT} - %-5p [%t:%C{1}@%L] - %m%n

              rootLogger = ${sys:zookeeper.root.logger}
              """,
            spec -> spec.path("conf/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void variablesOfAFileNamedForItsProduct() {
        rewriteRun(
          properties(
            """
              hive.log.threshold=ALL
              hive.root.logger=INFO,DRFA
              hive.log.dir=${java.io.tmpdir}/${user.name}
              hive.log.file=hive.log

              log4j.rootLogger=${hive.root.logger}
              log4j.threshold=${hive.log.threshold}

              log4j.appender.DRFA=org.apache.log4j.DailyRollingFileAppender
              log4j.appender.DRFA.File=${hive.log.dir}/${hive.log.file}
              log4j.appender.DRFA.DatePattern=.yyyy-MM-dd
              log4j.appender.DRFA.layout=org.apache.log4j.PatternLayout
              log4j.appender.DRFA.layout.ConversionPattern=%d{ISO8601} %-5p [%t]: %c{2} (%F:%M(%L)) - %m%n
              """,
            """
              property.hive.log.threshold = ALL
              property.hive.root.logger = INFO,DRFA
              property.hive.log.dir = ${sys:java.io.tmpdir}/${sys:user.name}
              property.hive.log.file = hive.log
              filter.threshold.type = ThresholdFilter
              filter.threshold.level = ${sys:hive.log.threshold}

              appender.DRFA.type = RollingFile
              appender.DRFA.name = DRFA
              appender.DRFA.fileName = ${sys:hive.log.dir}/${sys:hive.log.file}
              appender.DRFA.filePattern = ${sys:hive.log.dir}/${sys:hive.log.file}.%d{yyyy-MM-dd}
              appender.DRFA.policies.type = Policies
              appender.DRFA.policies.time.type = TimeBasedTriggeringPolicy
              appender.DRFA.policies.time.modulate = true
              appender.DRFA.layout.type = PatternLayout
              appender.DRFA.layout.pattern = %d{DEFAULT} %-5p [%t]: %c{2} (%F:%M(%L)) - %m%n

              rootLogger = ${sys:hive.root.logger}
              """,
            spec -> spec.path("conf/hive-log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void loggersOnlyInAFileOfAnotherName() {
        rewriteRun(
          properties(
            """
              # Loggers for the dev tools; the root logger keeps Log4j 1's default
              log4j.logger.org.apache.poi=DEBUG, console
              log4j.appender.console=org.apache.log4j.ConsoleAppender
              log4j.appender.console.layout=org.apache.log4j.SimpleLayout
              """,
            """
              appender.console.type = Console
              appender.console.name = console
              appender.console.layout.type = PatternLayout
              appender.console.layout.pattern = %p - %m%n

              rootLogger.level = DEBUG

              # Loggers for the dev tools; the root logger keeps Log4j 1's default
              logger.org_apache_poi.name = org.apache.poi
              logger.org_apache_poi.level = DEBUG
              logger.org_apache_poi.appenderRef.console.ref = console
              """,
            spec -> spec.path("src/resources/devtools/complete-log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void variablesNothingDefines() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=${log.level}, stdout, file
              log4j.logger.com.example=WARN
              log4j.logger.com.example.web=${web.level}
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.SimpleLayout
              log4j.appender.file=org.apache.log4j.FileAppender
              log4j.appender.file.File=${java.io.tmpdir}/${app.name}/app.log
              log4j.appender.file.layout=org.apache.log4j.SimpleLayout
              """,
            """
              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = %p - %m%n

              appender.file.type = File
              appender.file.name = file
              appender.file.fileName = ${sys:java.io.tmpdir}/${sys:app.name:-}/app.log
              appender.file.layout.type = PatternLayout
              appender.file.layout.pattern = %p - %m%n

              rootLogger = ${sys:log.level:-DEBUG}, stdout, file

              logger.com_example.name = com.example
              logger.com_example.level = WARN

              logger.com_example_web = ${sys:web.level:-WARN}
              logger.com_example_web.name = com.example.web
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void thresholdNothingDefines() {
        rewriteRun(
          xml(
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/">
                  <appender name="file" class="org.apache.log4j.FileAppender">
                      <param name="file" value="${java.io.tmpdir}/app.log"/>
                      <param name="threshold" value="${app.log.level}"/>
                      <layout class="org.apache.log4j.SimpleLayout"/>
                      <filter class="org.apache.log4j.varia.LevelRangeFilter">
                          <param name="LevelMin" value="${app.log.min}"/>
                          <param name="LevelMax" value="WARN"/>
                      </filter>
                  </appender>
                  <logger name="com.example">
                      <level value="${app.example.level}"/>
                  </logger>
                  <root>
                      <level value="INFO"/>
                      <appender-ref ref="file"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <Configuration>
                  <Appenders>
                      <File name="file" fileName="${sys:java.io.tmpdir}/app.log">
                          <PatternLayout pattern="%p - %m%n"/>
                          <Filters>
                              <ThresholdFilter level="${sys:app.log.level:-DEBUG}"/>
                              <LevelRangeFilter minLevel="WARN" maxLevel="${sys:app.log.min:-DEBUG}" onMatch="NEUTRAL" onMismatch="DENY"/>
                          </Filters>
                      </File>
                  </Appenders>
                  <Loggers>
                      <Logger name="com.example" level="${sys:app.example.level:-DEBUG}"/>
                      <Root level="INFO">
                          <AppenderRef ref="file"/>
                      </Root>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void escapesInXmlParams() {
        rewriteRun(
          xml(
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/">
                  <appender name="file" class="org.apache.log4j.FileAppender">
                      <param name="file" value="C:\\\\logs\\\\app.log"/>
                      <layout class="org.apache.log4j.PatternLayout">
                          <param name="ConversionPattern" value="%d\\t%p\\t%m
                              - %c\\n"/>
                      </layout>
                  </appender>
                  <root>
                      <level value="INFO"/>
                      <appender-ref ref="file"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <Configuration>
                  <Appenders>
                      <File name="file" fileName="C:\\logs\\app.log">
                          <PatternLayout pattern="%d&#9;%p&#9;%m                 - %c&#10;"/>
                      </File>
                  </Appenders>
                  <Loggers>
                      <Root level="INFO">
                          <AppenderRef ref="file"/>
                      </Root>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml")
          )
        );
    }

    @Test
    void patternDetails() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, stdout, stderr
              log.pattern=%d{ss.SSSS} %x %m%n
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
              log4j.appender.stdout.layout.ConversionPattern=%d{HH:mm:ss S} %-5p{%L} %3x - %m\\n
              log4j.appender.stderr=org.apache.log4j.ConsoleAppender
              log4j.appender.stderr.Target=System.err
              log4j.appender.stderr.layout=org.apache.log4j.PatternLayout
              log4j.appender.stderr.layout.ConversionPattern=${log.pattern}
              """,
            """
              property.log.pattern = %d{ss.'0'SSS} %notEmpty{%x} %m%n

              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = %d{HH:mm:ss SSS} %-5p\\\\{%L} %3notEmpty{%x} - %m\\n

              appender.stderr.type = Console
              appender.stderr.name = stderr
              appender.stderr.target = SYSTEM_ERR
              appender.stderr.layout.type = PatternLayout
              appender.stderr.layout.pattern = ${sys:log.pattern}

              rootLogger.level = INFO
              rootLogger.appenderRef.stdout.ref = stdout
              rootLogger.appenderRef.stderr.ref = stderr
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void numberNothingDefines() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, file
              log4j.appender.file=org.apache.log4j.RollingFileAppender
              log4j.appender.file.File=${java.io.tmpdir}/app.log
              log4j.appender.file.MaxFileSize=${app.log.size}
              log4j.appender.file.MaxBackupIndex=${app.log.backups}
              log4j.appender.file.layout=org.apache.log4j.SimpleLayout
              """,
            """
              appender.file.type = RollingFile
              appender.file.name = file
              appender.file.fileName = ${sys:java.io.tmpdir}/app.log
              appender.file.filePattern = ${sys:java.io.tmpdir}/app.log.%i
              appender.file.policies.type = Policies
              appender.file.policies.size.type = SizeBasedTriggeringPolicy
              appender.file.policies.size.size = ${sys:app.log.size:-10 MB}
              appender.file.strategy.type = DefaultRolloverStrategy
              appender.file.strategy.max = ${sys:app.log.backups:-1}
              appender.file.strategy.fileIndex = min
              appender.file.layout.type = PatternLayout
              appender.file.layout.pattern = %p - %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.file.ref = file
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void appenderNamesWithDots() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, system.out
              log4j.logger.com.example=DEBUG, app.file
              log4j.appender.system.out=org.apache.log4j.ConsoleAppender
              log4j.appender.system.out.layout=org.apache.log4j.SimpleLayout
              log4j.appender.app.file=org.apache.log4j.FileAppender
              log4j.appender.app.file.File=${java.io.tmpdir}/app.log
              log4j.appender.app.file.layout=org.apache.log4j.SimpleLayout
              """,
            """
              appender.system_out.type = Console
              appender.system_out.name = system.out
              appender.system_out.layout.type = PatternLayout
              appender.system_out.layout.pattern = %p - %m%n

              appender.app_file.type = File
              appender.app_file.name = app.file
              appender.app_file.fileName = ${sys:java.io.tmpdir}/app.log
              appender.app_file.layout.type = PatternLayout
              appender.app_file.layout.pattern = %p - %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.system_out.ref = system.out

              logger.com_example.name = com.example
              logger.com_example.level = DEBUG
              logger.com_example.appenderRef.app_file.ref = app.file
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void xLevelTraceAndFilterClassFollowedBySpace() {
        rewriteRun(
          properties(
            """
              log4j.threshold=TRACE#org.apache.log4j.xml.XLevel
              log4j.rootLogger=ALL, stdout
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.SimpleLayout
              log4j.appender.stdout.filter.1=org.apache.log4j.varia.DenyAllFilter\s
              """,
            """
              filter.threshold.type = ThresholdFilter
              filter.threshold.level = TRACE

              # TODO Migrate to Log4j 2: The level TRACE#org.apache.log4j.xml.XLevel of log4j.threshold lies just below DEBUG; TRACE is used in its place, which also lets events at TRACE through

              # TODO Migrate to Log4j 2: Log4j 1 couldn't load the filter org.apache.log4j.varia.DenyAllFilter, whose class name is followed by a space, so it is left out here too
              # log4j.appender.stdout.filter.1=org.apache.log4j.varia.DenyAllFilter
              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = %p - %m%n

              rootLogger.level = ALL
              rootLogger.appenderRef.stdout.ref = stdout
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void escapedLoggerName() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=WARN, stdout
              log4j.logger.org.apache.spark.repl.SparkIMain\\$exprTyper=INFO
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.SimpleLayout
              """,
            """
              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = %p - %m%n

              rootLogger.level = WARN
              rootLogger.appenderRef.stdout.ref = stdout

              logger.org_apache_spark_repl_SparkIMain_exprTyper.name = org.apache.spark.repl.SparkIMain$exprTyper
              logger.org_apache_spark_repl_SparkIMain_exprTyper.level = INFO
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void loggerDeclaredAgainAndLevelParam() {
        rewriteRun(
          xml(
            """
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/">
                  <appender name="debug" class="org.apache.log4j.ConsoleAppender">
                      <layout class="org.apache.log4j.SimpleLayout"/>
                  </appender>
                  <appender name="info" class="org.apache.log4j.ConsoleAppender">
                      <layout class="org.apache.log4j.SimpleLayout"/>
                  </appender>
                  <logger name="com.example" additivity="false">
                      <level value="DEBUG"/>
                      <appender-ref ref="debug"/>
                  </logger>
                  <logger name="com.example">
                      <level value="INFO"/>
                      <appender-ref ref="info"/>
                  </logger>
                  <root>
                      <param name="level" value="WARN"/>
                      <appender-ref ref="info"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <Configuration>
                  <Appenders>
                      <Console name="debug">
                          <PatternLayout pattern="%p - %m%n"/>
                      </Console>
                      <Console name="info">
                          <PatternLayout pattern="%p - %m%n"/>
                      </Console>
                  </Appenders>
                  <Loggers>
                      <Logger name="com.example" level="INFO">
                          <AppenderRef ref="info"/>
                      </Logger>
                      <Root level="WARN">
                          <AppenderRef ref="info"/>
                      </Root>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void percentInFileName() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, file
              log4j.appender.file=org.apache.log4j.RollingFileAppender
              log4j.appender.file.File=${java.io.tmpdir}/%HOME%/server.log
              log4j.appender.file.layout=org.apache.log4j.SimpleLayout
              """,
            """
              appender.file.type = RollingFile
              appender.file.name = file
              appender.file.fileName = ${sys:java.io.tmpdir}/%HOME%/server.log
              appender.file.filePattern = ${sys:java.io.tmpdir}/%%HOME%%/server.log.%i
              appender.file.policies.type = Policies
              appender.file.policies.size.type = SizeBasedTriggeringPolicy
              appender.file.policies.size.size = 10 MB
              appender.file.strategy.type = DefaultRolloverStrategy
              appender.file.strategy.max = 1
              appender.file.strategy.fileIndex = min
              appender.file.layout.type = PatternLayout
              appender.file.layout.pattern = %p - %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.file.ref = file
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void log4jKeyUsedAsVariable() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, stdout
              log4j.ConversionPattern=%p %c - %m%n
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
              log4j.appender.stdout.layout.ConversionPattern=${log4j.ConversionPattern}
              """,
            """
              property.log4j.ConversionPattern = %p %c - %m%n

              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = ${sys:log4j.ConversionPattern}

              rootLogger.level = INFO
              rootLogger.appenderRef.stdout.ref = stdout
              """,
            spec -> spec.path("src/main/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void settingsLog4j2Rejects() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, file, discard, nofile
              log4j.appender.file=org.apache.log4j.FileAppender
              log4j.appender.file.File=${java.io.tmpdir}/app.log
              log4j.appender.file.BufferedIO=false
              log4j.appender.file.BufferSize=16384
              log4j.appender.file.layout=org.apache.log4j.PatternLayout
              log4j.appender.file.layout.ConversionPattern=%d{dd/MM/yy hh:mm:ss:sss aa z} %p %m%n
              log4j.appender.discard=org.apache.log4j.varia.NullAppender
              log4j.appender.discard.Threshold=WARN
              log4j.appender.discard.layout=org.apache.log4j.PatternLayout
              log4j.appender.discard.layout.ConversionPattern=%m%n
              log4j.appender.nofile=org.apache.log4j.DailyRollingFileAppender
              log4j.appender.nofile.DatePattern='.'yyyy-MM-dd
              """,
            """
              appender.file.type = File
              appender.file.name = file
              appender.file.fileName = ${sys:java.io.tmpdir}/app.log
              appender.file.layout.type = PatternLayout
              appender.file.layout.pattern = %d{dd/MM/yy hh:mm:ss:'0'ss a z} %p %m%n

              appender.discard.type = Null
              appender.discard.name = discard

              # TODO Migrate to Log4j 2: Log4j 1 never opens the appender nofile, which names no File
              # log4j.appender.nofile=org.apache.log4j.DailyRollingFileAppender
              # log4j.appender.nofile.DatePattern='.'yyyy-MM-dd

              rootLogger.level = INFO
              rootLogger.appenderRef.file.ref = file
              rootLogger.appenderRef.discard.ref = discard
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void namedLoggerFromVariable() {
        rewriteRun(
          properties(
            """
              audit.logger=INFO, AUDIT
              log4j.rootLogger=WARN, CONSOLE
              log4j.logger.com.example.audit=${audit.logger}
              log4j.additivity.com.example.audit=false

              log4j.appender.CONSOLE=org.apache.log4j.ConsoleAppender
              log4j.appender.CONSOLE.layout=org.apache.log4j.SimpleLayout

              log4j.appender.AUDIT=org.apache.log4j.FileAppender
              log4j.appender.AUDIT.File=${java.io.tmpdir}/audit.log
              log4j.appender.AUDIT.layout=org.apache.log4j.SimpleLayout
              """,
            """
              property.audit.logger = INFO, AUDIT

              appender.CONSOLE.type = Console
              appender.CONSOLE.name = CONSOLE
              appender.CONSOLE.layout.type = PatternLayout
              appender.CONSOLE.layout.pattern = %p - %m%n

              appender.AUDIT.type = File
              appender.AUDIT.name = AUDIT
              appender.AUDIT.fileName = ${sys:java.io.tmpdir}/audit.log
              appender.AUDIT.layout.type = PatternLayout
              appender.AUDIT.layout.pattern = %p - %m%n

              rootLogger.level = WARN
              rootLogger.appenderRef.CONSOLE.ref = CONSOLE

              logger.com_example_audit = ${sys:audit.logger}
              logger.com_example_audit.name = com.example.audit
              logger.com_example_audit.additivity = false
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void loggersWithoutRootLogger() {
        rewriteRun(
          properties(
            """
              #log4j.rootLogger=INFO, CONSOLE
              log4j.logger.com.example=WARN, CONSOLE

              log4j.appender.CONSOLE=org.apache.log4j.ConsoleAppender
              log4j.appender.CONSOLE.layout=org.apache.log4j.PatternLayout
              log4j.appender.CONSOLE.layout.ConversionPattern=%d [%-5p] [%t] %c - %m%n
              """,
            """
              appender.CONSOLE.type = Console
              appender.CONSOLE.name = CONSOLE
              appender.CONSOLE.layout.type = PatternLayout
              appender.CONSOLE.layout.pattern = %d [%-5p] [%t] %c - %m%n

              rootLogger.level = DEBUG

              # log4j.rootLogger=INFO, CONSOLE
              logger.com_example.name = com.example
              logger.com_example.level = WARN
              logger.com_example.appenderRef.CONSOLE.ref = CONSOLE
              """,
            spec -> spec.path("src/test/resources/log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void syslogHostWithPort() {
        rewriteRun(
          properties(
            """
              syslog.port=5514
              log4j.rootLogger=INFO, SYSLOG, SYSLOG6
              log4j.appender.SYSLOG=org.apache.log4j.net.SyslogAppender
              log4j.appender.SYSLOG.SyslogHost=localhost:${syslog.port}
              log4j.appender.SYSLOG.Facility=LOCAL1
              log4j.appender.SYSLOG6=org.apache.log4j.net.SyslogAppender
              log4j.appender.SYSLOG6.SyslogHost=[::1]:1514
              """,
            """
              property.syslog.port = 5514

              appender.SYSLOG.type = Syslog
              appender.SYSLOG.name = SYSLOG
              appender.SYSLOG.host = localhost
              appender.SYSLOG.port = ${sys:syslog.port}
              appender.SYSLOG.protocol = UDP
              appender.SYSLOG.facility = LOCAL1

              appender.SYSLOG6.type = Syslog
              appender.SYSLOG6.name = SYSLOG6
              appender.SYSLOG6.host = ::1
              appender.SYSLOG6.port = 1514
              appender.SYSLOG6.protocol = UDP
              appender.SYSLOG6.facility = USER

              rootLogger.level = INFO
              rootLogger.appenderRef.SYSLOG.ref = SYSLOG
              rootLogger.appenderRef.SYSLOG6.ref = SYSLOG6
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void filtersWithBoundsLeftOut() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, RANGE, MATCH
              log4j.appender.RANGE=org.apache.log4j.ConsoleAppender
              log4j.appender.RANGE.layout=org.apache.log4j.TTCCLayout
              log4j.appender.RANGE.layout.DateFormat=iso8601
              log4j.appender.RANGE.filter.1=org.apache.log4j.varia.LevelRangeFilter
              log4j.appender.RANGE.filter.1.LevelMin=WARN
              log4j.appender.MATCH=org.apache.log4j.ConsoleAppender
              log4j.appender.MATCH.layout=org.apache.log4j.PatternLayout
              log4j.appender.MATCH.layout.ConversionPattern=%d{absolute} %m%n
              log4j.appender.MATCH.filter.1=org.apache.log4j.varia.LevelMatchFilter
              log4j.appender.MATCH.filter.1.AcceptOnMatch=false
              """,
            """
              appender.RANGE.type = Console
              appender.RANGE.name = RANGE
              appender.RANGE.layout.type = PatternLayout
              appender.RANGE.layout.pattern = %d{DEFAULT} [%t] %p %c %notEmpty{%x }- %m%n
              appender.RANGE.filter.1.type = LevelRangeFilter
              appender.RANGE.filter.1.minLevel = OFF
              appender.RANGE.filter.1.maxLevel = WARN
              appender.RANGE.filter.1.onMatch = NEUTRAL
              appender.RANGE.filter.1.onMismatch = DENY

              appender.MATCH.type = Console
              appender.MATCH.name = MATCH
              appender.MATCH.layout.type = PatternLayout
              appender.MATCH.layout.pattern = %d{ABSOLUTE} %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.RANGE.ref = RANGE
              rootLogger.appenderRef.MATCH.ref = MATCH
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void optionsReadAsLog4j1Does() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, file
              log4j.appender.file=org.apache.log4j.FileAppender
              log4j.appender.file.File=${java.io.tmpdir}/app.log
              log4j.appender.file.Append=yes
              log4j.appender.file.ImmediateFlush=TRUE
              log4j.appender.file.layout=org.apache.log4j.PatternLayout
              log4j.appender.file.layout.ConversionPattern=%d %p %m%n
              log4j.appender.file.layout.LocationInfo=true
              """,
            """
              # TODO Migrate to Log4j 2: Log4j 2's PatternLayout has no counterpart of the LocationInfo option
              # log4j.appender.file.layout.LocationInfo=true
              appender.file.type = File
              appender.file.name = file
              appender.file.fileName = ${sys:java.io.tmpdir}/app.log
              appender.file.immediateFlush = true
              appender.file.layout.type = PatternLayout
              appender.file.layout.pattern = %d %p %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.file.ref = file
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void datePatternWithUnterminatedQuote() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, daily
              log4j.appender.daily=org.apache.log4j.DailyRollingFileAppender
              log4j.appender.daily.File=app.log
              log4j.appender.daily.DatePattern='.'yyyy-MM-dd'
              log4j.appender.daily.layout=org.apache.log4j.SimpleLayout
              """,
            """
              appender.daily.type = RollingFile
              appender.daily.name = daily
              appender.daily.fileName = app.log
              appender.daily.filePattern = app.log.%d{yyyy-MM-dd}
              appender.daily.policies.type = Policies
              appender.daily.policies.time.type = TimeBasedTriggeringPolicy
              appender.daily.policies.time.modulate = true
              appender.daily.layout.type = PatternLayout
              appender.daily.layout.pattern = %p - %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.daily.ref = daily
              """,
            spec -> spec.path("log4j.properties")
          )
        );
    }

    @Test
    void nonAsciiValueIsEscaped() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, stdout
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
              log4j.appender.stdout.layout.ConversionPattern=\\u00e9 %m%n
              """,
            """
              appender.stdout.type = Console
              appender.stdout.name = stdout
              appender.stdout.layout.type = PatternLayout
              appender.stdout.layout.pattern = \\u00E9 %m%n

              rootLogger.level = INFO
              rootLogger.appenderRef.stdout.ref = stdout
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void unconvertedAppenderInVariable() {
        rewriteRun(
          properties(
            """
              app.root.logger=INFO,console,mail
              log4j.rootLogger=${app.root.logger}
              log4j.appender.console=org.apache.log4j.ConsoleAppender
              log4j.appender.console.layout=org.apache.log4j.SimpleLayout
              log4j.appender.mail=org.apache.log4j.net.SMTPAppender
              """,
            """
              property.app.root.logger = INFO,console

              appender.console.type = Console
              appender.console.name = console
              appender.console.layout.type = PatternLayout
              appender.console.layout.pattern = %p - %m%n

              # TODO Migrate to Log4j 2: The Log4j 1 appender org.apache.log4j.net.SMTPAppender is not converted; configure its Log4j 2 counterpart by hand
              # log4j.appender.mail=org.apache.log4j.net.SMTPAppender

              rootLogger = ${sys:app.root.logger}
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void xmlCustomLevelClassAndLevelWithoutValue() {
        rewriteRun(
          xml(
            """
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/">
                  <appender name="console" class="org.apache.log4j.ConsoleAppender">
                      <layout class="org.apache.log4j.SimpleLayout"/>
                  </appender>
                  <logger name="com.example.trace">
                      <level value="TRACE" class="org.apache.log4j.xml.XLevel"/>
                  </logger>
                  <logger name="com.example.empty">
                      <level/>
                  </logger>
                  <root>
                      <level value="WARN"/>
                      <appender-ref ref="console"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <Configuration>
                  <!-- TODO Migrate to Log4j 2: The level TRACE#org.apache.log4j.xml.XLevel of <logger name="com.example.trace"> lies just below DEBUG; TRACE is used in its place, which also lets events at TRACE through -->
                  <Appenders>
                      <Console name="console">
                          <PatternLayout pattern="%p - %m%n"/>
                      </Console>
                  </Appenders>
                  <Loggers>
                      <Logger name="com.example.trace" level="TRACE"/>
                      <Logger name="com.example.empty" level="DEBUG"/>
                      <Root level="WARN">
                          <AppenderRef ref="console"/>
                      </Root>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void propertiesBesideXml() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO
              """,
            spec -> spec.path("src/main/resources/log4j.properties")
          ),
          xml(
            """
              <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/">
                  <root>
                      <level value="info"/>
                  </root>
              </log4j:configuration>
              """,
            """
              <?xml version="1.0" encoding="UTF-8"?>
              <Configuration>
                  <Loggers>
                      <Root level="INFO"/>
                  </Loggers>
              </Configuration>
              """,
            spec -> spec.path("src/main/resources/log4j.xml").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void notALog4j1Configuration() {
            rewriteRun(
              properties(
                """
                  server.port=8080
                  logging.level.root=INFO
                  """,
                spec -> spec.path("src/main/resources/application.properties")
              ),
              xml(
                """
                  <configuration>
                      <appender name="STDOUT" class="ch.qos.logback.core.ConsoleAppender"/>
                      <root level="info">
                          <appender-ref ref="STDOUT"/>
                      </root>
                  </configuration>
                  """,
                spec -> spec.path("src/main/resources/logback.xml")
              )
            );
        }

        @Test
        void testFileInMainResources() {
            // Log4j 2 would load the log4j2-test.properties it becomes in production, ahead of log4j2.properties
            rewriteRun(
              properties(
                """
                  log4j.rootLogger=DEBUG, stdout
                  log4j.appender.stdout=org.apache.log4j.ConsoleAppender
                  log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
                  """,
                spec -> spec.path("src/main/resources/log4j-test.properties")
              )
            );
        }

        @Test
        void fileWithOtherSettings() {
            rewriteRun(
              properties(
                """
                  app.name=demo
                  log4j.rootLogger=INFO, stdout
                  log4j.appender.stdout=org.apache.log4j.ConsoleAppender
                  """,
                spec -> spec.path("conf/app.properties")
              )
            );
        }

        @Test
        void log4j2ConfigurationExists() {
            rewriteRun(
              properties(
                """
                  log4j.rootLogger=INFO, stdout
                  log4j.appender.stdout=org.apache.log4j.ConsoleAppender
                  """,
                spec -> spec.path("src/main/resources/log4j.properties")
              ),
              xml(
                """
                  <Configuration>
                      <Loggers>
                          <Root level="info"/>
                      </Loggers>
                  </Configuration>
                  """,
                spec -> spec.path("src/main/resources/log4j2.xml")
              )
            );
        }
    }
}
