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

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.AbstractConfiguration;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.apache.logging.log4j.core.config.properties.PropertiesConfigurationFactory;
import org.apache.logging.log4j.core.config.xml.XmlConfiguration;
import org.apache.logging.log4j.status.StatusData;
import org.apache.logging.log4j.status.StatusListener;
import org.apache.logging.log4j.status.StatusLogger;
import org.openrewrite.SourceFile;
import org.openrewrite.internal.ThrowingConsumer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Loads a converted configuration into Log4j 2.x Core, without the {@code log4j-1.2-api} bridge, and fails on any
 * warning or error Log4j reports while it builds the configuration.
 */
final class Log4j2ConfigAssertions {

    private Log4j2ConfigAssertions() {
    }

    static <S extends SourceFile> ThrowingConsumer<S> loadsInLog4j2() {
        return sourceFile -> assertThat(load(sourceFile.printAll(), sourceFile.getSourcePath().toString()))
          .as("Log4j 2 status messages for %s", sourceFile.getSourcePath())
          .isEmpty();
    }

    static List<String> load(String text, String fileName) {
        List<String> messages = new ArrayList<>();
        StatusListener listener = new StatusListener() {
            @Override
            public void log(StatusData data) {
                messages.add(data.getLevel() + " " + data.getMessage().getFormattedMessage());
            }

            @Override
            public Level getStatusLevel() {
                return Level.WARN;
            }

            @Override
            public void close() {
            }
        };
        StatusLogger.getLogger().registerListener(listener);
        try {
            LoggerContext context = new LoggerContext("test");
            ConfigurationSource source = new ConfigurationSource(new ByteArrayInputStream(text.getBytes(UTF_8)));
            AbstractConfiguration configuration = fileName.endsWith(".xml") ?
              new XmlConfiguration(context, source) :
              (AbstractConfiguration) new PropertiesConfigurationFactory().getConfiguration(context, source);
            configuration.start();
            configuration.stop();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            StatusLogger.getLogger().removeListener(listener);
        }
        return messages;
    }
}
