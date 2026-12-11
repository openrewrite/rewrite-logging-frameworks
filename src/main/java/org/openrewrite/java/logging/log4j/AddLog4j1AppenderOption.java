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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class AddLog4j1AppenderOption extends Recipe {

    private static final Pattern APPENDER = Pattern.compile("log4j\\.appender\\.[^.]+(?:\\.filter\\.[^.]+)?");

    @Option(displayName = "Log4j 1.x appender or filter class",
            description = "The fully qualified name of the Log4j 1.x appender or filter class.",
            example = "org.apache.log4j.RollingFileAppender")
    String log4j1Class;

    @Option(displayName = "Option",
            description = "The name of the option.",
            example = "MaxFileSize")
    String option;

    @Option(displayName = "Value",
            description = "The value Log4j 1.x uses when the option isn't set.",
            example = "10MB")
    String value;

    String displayName = "Add the default of a Log4j 1.x appender or filter option";

    String description = "In a `log4j.properties`, adds `log4j.appender.<name>.<option>=<value>`, or " +
                         "`log4j.appender.<name>.filter.<id>.<option>=<value>`, to each appender or filter of the given " +
                         "class that doesn't set the option, so that the steps after it convert Log4j 1.x's default along " +
                         "with the options that are set.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                // Log4j 1 sets an option as a bean property, so its first letter may be either case
                Set<String> set = new HashSet<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        set.add(((Properties.Entry) content).getKey().toLowerCase(Locale.ROOT));
                    }
                }
                return file.withContent(ListUtils.flatMap(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    Matcher m = APPENDER.matcher(entry.getKey());
                    String key = entry.getKey() + "." + option;
                    if (!m.matches() || !log4j1Class.equals(entry.getValue().getText().trim()) ||
                        set.contains(key.toLowerCase(Locale.ROOT))) {
                        return content;
                    }
                    return Arrays.asList(entry, entry.withId(Tree.randomId()).withPrefix("\n").withKey(key)
                            .withValue(entry.getValue().withId(Tree.randomId()).withText(value)));
                }));
            }
        };
    }
}
