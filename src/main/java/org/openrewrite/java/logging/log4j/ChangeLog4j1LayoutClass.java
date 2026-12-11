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
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class ChangeLog4j1LayoutClass extends Recipe {

    private static final Pattern LAYOUT = Pattern.compile("log4j\\.appender\\.([^.]+)\\.layout");

    @Option(displayName = "Log4j 1.x layout class",
            description = "The fully qualified name of the Log4j 1.x layout class.",
            example = "org.apache.log4j.SimpleLayout")
    String log4j1Class;

    @Option(displayName = "Log4j 2.x layout type",
            description = "The plugin name of the Log4j 2.x layout.",
            example = "PatternLayout")
    String type;

    @Option(displayName = "Pattern",
            description = "The pattern of a Log4j 2.x `PatternLayout` that prints what the Log4j 1.x layout printed, " +
                          "for a layout that takes no pattern of its own.",
            example = "%p - %m%n",
            required = false)
    @Nullable
    String pattern;

    String displayName = "Change a Log4j 1.x layout class to a Log4j 2.x layout type";

    String description = "In a `log4j.properties`, replaces `log4j.appender.<name>.layout=<class>` with " +
                         "`appender.<name>.layout.type=<type>`, and adds `appender.<name>.layout.pattern` when a pattern " +
                         "is given. The layout's options are left as they are.";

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
                    Matcher m = LAYOUT.matcher(entry.getKey());
                    if (!m.matches() || !log4j1Class.equals(entry.getValue().getText().trim())) {
                        return content;
                    }
                    String prefix = "appender." + m.group(1) + ".layout.";
                    Properties.Entry typeEntry = entry.withKey(prefix + "type").withValue(entry.getValue().withText(type));
                    if (pattern == null) {
                        return typeEntry;
                    }
                    return Arrays.asList(typeEntry,
                            entry.withId(Tree.randomId()).withPrefix("\n")
                                    .withKey(prefix + "pattern")
                                    .withValue(entry.getValue().withId(Tree.randomId()).withText(pattern)));
                }));
            }
        };
    }
}
