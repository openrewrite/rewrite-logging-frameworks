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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Option;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class ChangeLog4j1AppenderOption extends Recipe {

    private static final Pattern OPTION = Pattern.compile("log4j\\.appender\\.([^.]+)\\.(.+)");

    @Option(displayName = "Log4j 2.x types",
            description = "The Log4j 2.x types, separated by commas, of the appenders whose option is changed. For an " +
                          "option of the layout or of a filter, the types of the layout or the filter.",
            example = "File, RollingFile")
    String types;

    @Option(displayName = "Log4j 1.x option",
            description = "The name of the Log4j 1.x option, after the appender's name. Log4j 1.x reads the first letter " +
                          "of each part in either case, and so does this recipe. A `*` stands for any part, as the id " +
                          "of a filter in `filter.*.LevelMin`.",
            example = "File")
    String option;

    @Option(displayName = "Log4j 2.x key",
            description = "The key of the Log4j 2.x setting, after `appender.<name>.`. Each `*` is the part that the " +
                          "`*` of the option stood for.",
            example = "fileName")
    String key;

    String displayName = "Change a Log4j 1.x appender option to a Log4j 2.x setting";

    String description = "In a `log4j.properties`, replaces `log4j.appender.<name>.<option>` with `appender.<name>.<key>` " +
                         "when the appender, or the layout or filter the option belongs to, has one of the given Log4j 2.x " +
                         "types. On a component of any other type the option is left as it is.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        Set<String> typeSet = new HashSet<>();
        for (String type : types.split(",")) {
            typeSet.add(type.trim());
        }
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Map<String, String> values = new HashMap<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        values.put(((Properties.Entry) content).getKey(), ((Properties.Entry) content).getValue().getText().trim());
                    }
                }
                return file.withContent(ListUtils.map(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    Matcher m = OPTION.matcher(entry.getKey());
                    String[] parts = m.matches() ? sameOption(m.group(2)) : null;
                    if (parts == null) {
                        return content;
                    }
                    // The type of the component the option belongs to, as the appender, its layout or one of its filters
                    String component = String.join(".", Arrays.copyOf(parts, parts.length - 1));
                    String typeKey = "appender." + m.group(1) + (component.isEmpty() ? "" : "." + component) + ".type";
                    if (!typeSet.contains(values.get(typeKey))) {
                        return content;
                    }
                    String newKey = key;
                    String[] expected = option.split("\\.", -1);
                    for (int i = 0; i < parts.length; i++) {
                        if ("*".equals(expected[i])) {
                            newKey = newKey.replaceFirst("\\*", Matcher.quoteReplacement(parts[i]));
                        }
                    }
                    return entry.withKey("appender." + m.group(1) + "." + newKey);
                }));
            }
        };
    }

    /**
     * The parts of the option, or null for another option. Log4j 1.x sets an option as a bean property, so the first
     * letter of each part may be either case, and a {@code *} stands for any part, such as a filter's id.
     */
    private String @Nullable [] sameOption(String name) {
        String[] parts = name.split("\\.", -1);
        String[] expected = option.split("\\.", -1);
        if (parts.length != expected.length) {
            return null;
        }
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty() || !"*".equals(expected[i]) && (!parts[i].substring(1).equals(expected[i].substring(1)) ||
                Character.toLowerCase(parts[i].charAt(0)) != Character.toLowerCase(expected[i].charAt(0)))) {
                return null;
            }
        }
        return parts;
    }
}
