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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class ChangeLog4j1AppenderClass extends Recipe {

    private static final Pattern APPENDER = Pattern.compile("log4j\\.appender\\.([^.]+)");

    @Option(displayName = "Log4j 1.x appender class",
            description = "The fully qualified name of the Log4j 1.x appender class.",
            example = "org.apache.log4j.ConsoleAppender")
    String log4j1Class;

    @Option(displayName = "Log4j 2.x appender type",
            description = "The plugin name of the Log4j 2.x appender.",
            example = "Console")
    String type;

    String displayName = "Change a Log4j 1.x appender class to a Log4j 2.x appender type";

    String description = "In a `log4j.properties`, replaces `log4j.appender.<name>=<class>` with " +
                         "`appender.<name>.type=<type>` and `appender.<name>.name=<name>`, which Log4j 2.x requires. " +
                         "The appender's options are left as they are.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                return file.withContent(ListUtils.flatMap(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    Matcher m = APPENDER.matcher(entry.getKey());
                    if (!m.matches() || !log4j1Class.equals(entry.getValue().getText().trim())) {
                        return content;
                    }
                    String name = m.group(1);
                    return Arrays.asList(
                            entry.withKey("appender." + name + ".type").withValue(entry.getValue().withText(type)),
                            entry.withId(Tree.randomId()).withPrefix("\n")
                                    .withKey("appender." + name + ".name")
                                    .withValue(entry.getValue().withId(Tree.randomId()).withText(name)));
                }));
            }
        };
    }
}
