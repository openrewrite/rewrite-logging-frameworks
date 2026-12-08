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
import static org.openrewrite.java.logging.log4j.Log4j2ConfigAssertions.loadsInLog4j2;
import static org.openrewrite.properties.Assertions.properties;
import static org.openrewrite.xml.Assertions.xml;

class MigrateLog4j1PropertiesConfigurationTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.openrewrite.java.logging.log4j.MigrateLog4j1PropertiesConfiguration");
    }

    @DocumentExample
    @Test
    void consoleFileAndLoggers() {
        rewriteRun(
          properties(
            """
              # Where the logs go
              log.dir=${java.io.tmpdir}/app
              log4j.rootLogger=INFO, stdout, file

              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.Target=System.err
              log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
              log4j.appender.stdout.layout.ConversionPattern=%d %-5p %c - %m%n

              log4j.appender.file=org.apache.log4j.FileAppender
              log4j.appender.file.file=${log.dir}/app.log
              log4j.appender.file.append=false
              log4j.appender.file.layout=org.apache.log4j.SimpleLayout

              log4j.logger.com.example=DEBUG, file
              log4j.additivity.com.example=false
              """,
            """
              # Where the logs go
              property.log.dir=${sys:java.io.tmpdir:-}/app
              rootLogger=INFO, stdout, file

              appender.stdout.type=Console
              appender.stdout.name=stdout
              appender.stdout.target=SYSTEM_ERR
              appender.stdout.layout.type=PatternLayout
              appender.stdout.layout.pattern=%d %-5p %c - %m%n

              appender.file.type=File
              appender.file.name=file
              appender.file.fileName=${sys:log.dir:-}/app.log
              appender.file.append=false
              appender.file.layout.type=PatternLayout
              appender.file.layout.pattern=%p - %m%n

              logger.com_example.name=com.example
              logger.com_example=DEBUG, file
              logger.com_example.additivity=false
              """,
            spec -> spec.path("src/main/resources/log4j.properties")
              .afterRecipe(file -> assertThat(file.getSourcePath()).hasToString("src/main/resources/log4j2.properties"))
              .afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void unconvertedSettingsAreCommentedOut() {
        rewriteRun(
          properties(
            """
              log4j.reset=true
              log4j.rootLogger=INFO, stdout, mail, missing

              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              log4j.appender.stdout.ErrorHandler=org.apache.log4j.varia.FallbackErrorHandler
              log4j.appender.stdout.layout=org.apache.log4j.PatternLayout
              log4j.appender.stdout.layout.ConversionPattern=%m%n

              log4j.appender.mail=org.apache.log4j.net.SMTPAppender
              log4j.appender.mail.To=ops@example.com
              log4j.appender.mail.layout=org.apache.log4j.PatternLayout
              """,
            """
              # TODO Migrate to Log4j 2: log4j.reset has no Log4j 2 counterpart
              # log4j.reset=true
              # TODO Migrate to Log4j 2: rootLogger no longer refers to mail, missing, which Log4j 2 doesn't have
              rootLogger=INFO, stdout

              appender.stdout.type=Console
              appender.stdout.name=stdout
              # TODO Migrate to Log4j 2: log4j.appender.stdout.ErrorHandler has no Log4j 2 counterpart
              # log4j.appender.stdout.ErrorHandler=org.apache.log4j.varia.FallbackErrorHandler
              appender.stdout.layout.type=PatternLayout
              appender.stdout.layout.pattern=%m%n

              # TODO Migrate to Log4j 2: The appender mail of class org.apache.log4j.net.SMTPAppender has no Log4j 2 counterpart
              # log4j.appender.mail=org.apache.log4j.net.SMTPAppender
              # log4j.appender.mail.To=ops@example.com
              # appender.mail.layout.type=PatternLayout
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void loggerLevelsAsLog4j1ReadsThem() {
        rewriteRun(
          properties(
            """
              log4j.rootCategory=, stdout \t
              log4j.logger.com.example=${example.level}
              log4j.logger.com.example.inherits=INHERITED, stdout
              log4j.category.com.example.unknown=VERBOSE
              log4j.logger.com.example.xlevel=TRACE#org.apache.log4j.xml.XLevel
              log4j.additivity.com.undeclared=false
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              """,
            """
              rootLogger=DEBUG, stdout
              logger.com_example.name=com.example
              logger.com_example=${sys:example.level:-DEBUG}
              logger.com_example_inherits.name=com.example.inherits
              logger.com_example_inherits.appenderRef.stdout.ref=stdout
              logger.com_example_unknown.name=com.example.unknown
              logger.com_example_unknown=DEBUG
              logger.com_example_xlevel.name=com.example.xlevel
              logger.com_example_xlevel=TRACE
              # TODO Migrate to Log4j 2: log4j.additivity.com.undeclared has no Log4j 2 counterpart
              # log4j.additivity.com.undeclared=false
              appender.stdout.type=Console
              appender.stdout.name=stdout
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void unsetVariableInheritsTheAncestorsLevel() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=WARN, stdout
              log4j.logger.com.example=INFO
              log4j.logger.com.example.service=${service.level}
              log4j.appender.stdout=org.apache.log4j.ConsoleAppender
              """,
            """
              rootLogger=WARN, stdout
              logger.com_example.name=com.example
              logger.com_example=INFO
              logger.com_example_service.name=com.example.service
              logger.com_example_service=${sys:service.level:-INFO}
              appender.stdout.type=Console
              appender.stdout.name=stdout
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void loggerValueInVariable() {
        rewriteRun(
          properties(
            """
              root.logger=INFO, console, missing
              log4j.rootLogger=${root.logger}
              log4j.appender.console=org.apache.log4j.ConsoleAppender
              """,
            """
              # TODO Migrate to Log4j 2: property.root.logger no longer refers to missing, which Log4j 2 doesn't have
              property.root.logger=INFO, console
              rootLogger=${sys:root.logger:-DEBUG}
              appender.console.type=Console
              appender.console.name=console
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void optionOfAnotherAppenderType() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, console
              log4j.appender.console=org.apache.log4j.ConsoleAppender
              log4j.appender.console.File=app.log
              log4j.appender.console.target=system.out
              """,
            """
              rootLogger=INFO, console
              appender.console.type=Console
              appender.console.name=console
              # TODO Migrate to Log4j 2: log4j.appender.console.File has no Log4j 2 counterpart
              # log4j.appender.console.File=app.log
              appender.console.target=SYSTEM_OUT
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void rollingFile() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, R
              log4j.appender.R=org.apache.log4j.RollingFileAppender
              log4j.appender.R.File=${java.io.tmpdir}/app.log
              log4j.appender.R.MaxBackupIndex=5
              log4j.appender.R.layout=org.apache.log4j.PatternLayout
              log4j.appender.R.layout.ConversionPattern=%d %p %c - %m%n
              """,
            """
              rootLogger=INFO, R
              appender.R.type=RollingFile
              appender.R.name=R
              appender.R.policies.type=Policies
              appender.R.policies.size.type=SizeBasedTriggeringPolicy
              appender.R.policies.size.size=10MB
              appender.R.fileName=${sys:java.io.tmpdir:-}/app.log
              appender.R.filePattern=${sys:java.io.tmpdir:-}/app.log.%i
              appender.R.strategy.type=DefaultRolloverStrategy
              appender.R.strategy.fileIndex=min
              appender.R.strategy.max=5
              appender.R.layout.type=PatternLayout
              appender.R.layout.pattern=%d %p %c - %m%n
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void dailyRollingFile() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, D
              log4j.appender.D=org.apache.log4j.DailyRollingFileAppender
              log4j.appender.D.File=${java.io.tmpdir}/app.log
              log4j.appender.D.layout=org.apache.log4j.PatternLayout
              log4j.appender.D.layout.ConversionPattern=%d %p %c - %m%n\s
              log4j.appender.D.DatePattern='.'yyyy-MM-dd-HH
              """,
            """
              rootLogger=INFO, D
              appender.D.type=RollingFile
              appender.D.name=D
              appender.D.fileName=${sys:java.io.tmpdir:-}/app.log
              appender.D.filePattern=${sys:java.io.tmpdir:-}/app.log%d{'.'yyyy-MM-dd-HH}
              appender.D.policies.type=Policies
              appender.D.policies.time.type=TimeBasedTriggeringPolicy
              appender.D.layout.type=PatternLayout
              appender.D.layout.pattern=%d %p %c - %m%n\s
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void bracesThatLog4j1Prints() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, A
              log4j.appender.A=org.apache.log4j.ConsoleAppender
              log4j.appender.A.layout=org.apache.log4j.PatternLayout
              log4j.appender.A.layout.ConversionPattern=%5p{%F:%L} %c{1}{x} %d{HH} %%p{y} - %m%n
              """,
            """
              rootLogger=INFO, A
              appender.A.type=Console
              appender.A.name=A
              appender.A.layout.type=PatternLayout
              appender.A.layout.pattern=%5p\\\\{%F:%L} %c{1}\\\\{x} %d{HH} %%p{y} - %m%n
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void rollingFileNames() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, R, E
              log4j.appender.R=org.apache.log4j.RollingFileAppender
              log4j.appender.R.File=${java.io.tmpdir}/%HOME%/app.log
              log4j.appender.R.layout=org.apache.log4j.PatternLayout
              log4j.appender.R.layout.ConversionPattern=%m%n
              log4j.appender.E=org.apache.log4j.DailyRollingFileAppender
              log4j.appender.E.File=
              log4j.appender.E.layout=org.apache.log4j.PatternLayout
              log4j.appender.E.layout.ConversionPattern=%m%n
              """,
            """
              # TODO Migrate to Log4j 2: rootLogger no longer refers to E, which Log4j 2 doesn't have
              rootLogger=INFO, R
              appender.R.type=RollingFile
              appender.R.name=R
              appender.R.strategy.type=DefaultRolloverStrategy
              appender.R.strategy.fileIndex=min
              appender.R.strategy.max=1
              appender.R.policies.type=Policies
              appender.R.policies.size.type=SizeBasedTriggeringPolicy
              appender.R.policies.size.size=10MB
              appender.R.fileName=${sys:java.io.tmpdir:-}/%HOME%/app.log
              appender.R.filePattern=${sys:java.io.tmpdir:-}/%%HOME%%/app.log.%i
              appender.R.layout.type=PatternLayout
              appender.R.layout.pattern=%m%n
              # TODO Migrate to Log4j 2: The appender E has no File, so Log4j 1 wrote nothing
              # appender.E.type=RollingFile
              # appender.E.name=E
              # log4j.appender.E.DatePattern='.'yyyy-MM-dd
              # appender.E.fileName=
              # appender.E.layout.type=PatternLayout
              # appender.E.layout.pattern=%m%n
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void fileOfAnAppenderOfAnotherType() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, F, R
              log4j.appender.F=org.apache.log4j.FileAppender
              log4j.appender.F.File=${java.io.tmpdir}/app.log
              log4j.appender.F.layout=org.apache.log4j.SimpleLayout
              log4j.appender.R=org.apache.log4j.RollingFileAppender
              log4j.appender.R.File=${java.io.tmpdir}/app.log
              log4j.appender.R.layout=org.apache.log4j.SimpleLayout
              """,
            """
              # TODO Migrate to Log4j 2: rootLogger no longer refers to R, which Log4j 2 doesn't have
              rootLogger=INFO, F
              appender.F.type=File
              appender.F.name=F
              appender.F.fileName=${sys:java.io.tmpdir:-}/app.log
              appender.F.layout.type=PatternLayout
              appender.F.layout.pattern=%p - %m%n
              # TODO Migrate to Log4j 2: The appender R writes the file of F, which Log4j 2 allows only for appenders of the same type
              # appender.R.type=RollingFile
              # appender.R.name=R
              # appender.R.strategy.type=DefaultRolloverStrategy
              # appender.R.strategy.fileIndex=min
              # appender.R.strategy.max=1
              # appender.R.policies.type=Policies
              # appender.R.policies.size.type=SizeBasedTriggeringPolicy
              # appender.R.policies.size.size=10MB
              # appender.R.fileName=${sys:java.io.tmpdir:-}/app.log
              # appender.R.filePattern=${sys:java.io.tmpdir:-}/app.log.%i
              # appender.R.layout.type=PatternLayout
              # appender.R.layout.pattern=%p - %m%n
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void thresholds() {
        rewriteRun(
          properties(
            """
              log4j.debug=true
              log4j.threshold=TRACE#org.apache.log4j.xml.XLevel
              log4j.rootLogger=TRACE, A, B, C
              log4j.appender.A=org.apache.log4j.ConsoleAppender
              log4j.appender.A.Threshold=warn
              log4j.appender.A.layout=org.apache.log4j.SimpleLayout
              log4j.appender.B=org.apache.log4j.ConsoleAppender
              log4j.appender.B.threshold=${b.threshold}
              log4j.appender.B.layout=org.apache.log4j.SimpleLayout
              log4j.appender.C=org.apache.log4j.ConsoleAppender
              log4j.appender.C.Threshold=VERBOSE
              log4j.appender.C.layout=org.apache.log4j.SimpleLayout
              """,
            """
              status=DEBUG
              filter.threshold.type=ThresholdFilter
              filter.threshold.level=TRACE
              rootLogger=TRACE, A, B, C
              appender.A.type=Console
              appender.A.name=A
              appender.A.filter.threshold.type=ThresholdFilter
              appender.A.filter.threshold.level=warn
              appender.A.layout.type=PatternLayout
              appender.A.layout.pattern=%p - %m%n
              appender.B.type=Console
              appender.B.name=B
              appender.B.filter.threshold.type=ThresholdFilter
              appender.B.filter.threshold.level=${sys:b.threshold:-DEBUG}
              appender.B.layout.type=PatternLayout
              appender.B.layout.pattern=%p - %m%n
              appender.C.type=Console
              appender.C.name=C
              appender.C.filter.threshold.type=ThresholdFilter
              appender.C.filter.threshold.level=DEBUG
              appender.C.layout.type=PatternLayout
              appender.C.layout.pattern=%p - %m%n
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void conversionsThatPrintOtherwise() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, A
              log4j.appender.A=org.apache.log4j.ConsoleAppender
              log4j.appender.A.layout=org.apache.log4j.PatternLayout
              log4j.appender.A.layout.ConversionPattern=%d{ISO8601} %-5x%x %%x %d{absolute} %d{HH:mm:ss.S} %d{ss.SSSS} %d{mm:ss:sss} - %m%n\s
              log4j.appender.A.Target=System.err\s
              """,
            """
              rootLogger=INFO, A
              appender.A.type=Console
              appender.A.name=A
              appender.A.layout.type=PatternLayout
              appender.A.layout.pattern=%d{yyyy-MM-dd HH:mm:ss,SSS} %-5notEmpty{%x}%notEmpty{%x} %%x %d{ABSOLUTE} %d{HH:mm:ss.SSS} %d{ss.'0'SSS} %d{mm:ss:'0'ss} - %m%n\s
              appender.A.target=SYSTEM_ERR
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void appenderNamesWithDots() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, system.out
              log4j.logger.com.example=DEBUG, file.out
              log4j.appender.system.out=org.apache.log4j.ConsoleAppender
              log4j.appender.system.out.layout=org.apache.log4j.SimpleLayout
              log4j.appender.file.out=org.apache.log4j.FileAppender
              log4j.appender.file.out.File=${java.io.tmpdir}/app.log
              log4j.appender.file.out.layout=org.apache.log4j.SimpleLayout
              """,
            """
              rootLogger=INFO, system_out
              logger.com_example.name=com.example
              logger.com_example=DEBUG, file_out
              appender.system_out.type=Console
              appender.system_out.name=system_out
              appender.system_out.layout.type=PatternLayout
              appender.system_out.layout.pattern=%p - %m%n
              appender.file_out.type=File
              appender.file_out.name=file_out
              appender.file_out.fileName=${sys:java.io.tmpdir:-}/app.log
              appender.file_out.layout.type=PatternLayout
              appender.file_out.layout.pattern=%p - %m%n
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void htmlLayout() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=INFO, H
              log4j.appender.H=org.apache.log4j.FileAppender
              log4j.appender.H.File=${java.io.tmpdir}/app.html
              log4j.appender.H.layout=org.apache.log4j.HTMLLayout
              log4j.appender.H.layout.Title=Application log
              log4j.appender.H.layout.locationInfo=true
              """,
            """
              rootLogger=INFO, H
              appender.H.type=File
              appender.H.name=H
              appender.H.fileName=${sys:java.io.tmpdir:-}/app.html
              appender.H.layout.type=HtmlLayout
              appender.H.layout.title=Application log
              appender.H.layout.locationInfo=true
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Test
    void filters() {
        rewriteRun(
          properties(
            """
              log4j.rootLogger=TRACE, R, M, S, D, T
              log4j.appender.R=org.apache.log4j.ConsoleAppender
              log4j.appender.R.layout=org.apache.log4j.SimpleLayout
              log4j.appender.R.filter.range=org.apache.log4j.varia.LevelRangeFilter
              log4j.appender.R.filter.range.LevelMin=INFO
              log4j.appender.R.filter.range.levelMax=WARN
              log4j.appender.R.filter.range.AcceptOnMatch=true
              log4j.appender.M=org.apache.log4j.ConsoleAppender
              log4j.appender.M.layout=org.apache.log4j.SimpleLayout
              log4j.appender.M.filter.match=org.apache.log4j.varia.LevelMatchFilter
              log4j.appender.M.filter.match.LevelToMatch=ERROR
              log4j.appender.S=org.apache.log4j.ConsoleAppender
              log4j.appender.S.layout=org.apache.log4j.SimpleLayout
              log4j.appender.S.filter.text=org.apache.log4j.varia.StringMatchFilter
              log4j.appender.S.filter.text.StringToMatch=password
              log4j.appender.S.filter.text.AcceptOnMatch=false
              log4j.appender.D=org.apache.log4j.ConsoleAppender
              log4j.appender.D.layout=org.apache.log4j.SimpleLayout
              log4j.appender.D.filter.deny=org.apache.log4j.varia.DenyAllFilter
              log4j.appender.T=org.apache.log4j.ConsoleAppender
              log4j.appender.T.Threshold=WARN
              log4j.appender.T.layout=org.apache.log4j.SimpleLayout
              log4j.appender.T.filter.match=org.apache.log4j.varia.LevelMatchFilter
              log4j.appender.T.filter.match.LevelToMatch=INFO
              """,
            """
              rootLogger=TRACE, R, M, S, D, T
              appender.R.type=Console
              appender.R.name=R
              appender.R.layout.type=PatternLayout
              appender.R.layout.pattern=%p - %m%n
              appender.R.filter.range.type=LevelRangeFilter
              appender.R.filter.range.maxLevel=INFO
              appender.R.filter.range.minLevel=WARN
              appender.R.filter.range.onMatch=ACCEPT
              appender.M.type=Console
              appender.M.name=M
              appender.M.layout.type=PatternLayout
              appender.M.layout.pattern=%p - %m%n
              appender.M.filter.match.type=LevelMatchFilter
              appender.M.filter.match.onMismatch=NEUTRAL
              appender.M.filter.match.onMatch=ACCEPT
              appender.M.filter.match.level=ERROR
              appender.S.type=Console
              appender.S.name=S
              appender.S.layout.type=PatternLayout
              appender.S.layout.pattern=%p - %m%n
              appender.S.filter.text.type=StringMatchFilter
              appender.S.filter.text.onMismatch=NEUTRAL
              appender.S.filter.text.text=password
              appender.S.filter.text.onMatch=DENY
              appender.D.type=Console
              appender.D.name=D
              appender.D.layout.type=PatternLayout
              appender.D.layout.pattern=%p - %m%n
              appender.D.filter.deny.type=DenyAllFilter
              appender.T.type=Console
              appender.T.name=T
              appender.T.filter.threshold.type=ThresholdFilter
              appender.T.filter.threshold.level=WARN
              appender.T.layout.type=PatternLayout
              appender.T.layout.pattern=%p - %m%n
              # TODO Migrate to Log4j 2: Log4j 2 properties can't keep the order in which Log4j 1 applies the threshold and filters of the appender T
              # log4j.appender.T.filter.match=org.apache.log4j.varia.LevelMatchFilter
              # log4j.appender.T.filter.match.AcceptOnMatch=true
              # log4j.appender.T.filter.match.LevelToMatch=INFO
              """,
            spec -> spec.path("log4j.properties").afterRecipe(loadsInLog4j2())
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void log4jXmlBeside() {
            rewriteRun(
              properties(
                """
                  log4j.rootLogger=INFO
                  """,
                spec -> spec.path("src/main/resources/log4j.properties")
              ),
              xml(
                """
                  <log4j:configuration xmlns:log4j="http://jakarta.apache.org/log4j/"/>
                  """,
                spec -> spec.path("src/main/resources/log4j.xml")
              )
            );
        }

        @Test
        void notALog4j1Configuration() {
            rewriteRun(
              properties(
                """
                  log4j2.rootLogger.level=INFO
                  """,
                spec -> spec.path("log4j.properties")
              ),
              properties(
                """
                  log4j.rootLogger=INFO
                  """,
                spec -> spec.path("application.properties")
              )
            );
        }

        @Test
        void log4j2ConfigurationBeside() {
            rewriteRun(
              properties(
                """
                  log4j.rootLogger=INFO
                  """,
                spec -> spec.path("src/main/resources/log4j.properties")
              ),
              xml(
                """
                  <Configuration/>
                  """,
                spec -> spec.path("src/main/resources/log4j2.xml")
              )
            );
        }
    }
}
