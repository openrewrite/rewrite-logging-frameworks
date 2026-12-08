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
                          "option of the layout, the types of the layout.",
            example = "File, RollingFile")
    String types;

    @Option(displayName = "Log4j 1.x option",
            description = "The name of the Log4j 1.x option, after the appender's name. Log4j 1.x reads the first letter " +
                          "of each part in either case, and so does this recipe.",
            example = "File")
    String option;

    @Option(displayName = "Log4j 2.x key",
            description = "The key of the Log4j 2.x setting, after `appender.<name>.`.",
            example = "fileName")
    String key;

    String displayName = "Change a Log4j 1.x appender option to a Log4j 2.x setting";

    String description = "In a `log4j.properties`, replaces `log4j.appender.<name>.<option>` with `appender.<name>.<key>` " +
                         "when the appender, or its layout for an option that starts with `layout.`, has one of the given " +
                         "Log4j 2.x types. On an appender of any other type the option is left as it is.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        Set<String> typeSet = new HashSet<>();
        for (String type : types.split(",")) {
            typeSet.add(type.trim());
        }
        String component = option.startsWith("layout.") ? ".layout.type" : ".type";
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
                    if (m.matches() && sameOption(m.group(2)) && typeSet.contains(values.get("appender." + m.group(1) + component))) {
                        return entry.withKey("appender." + m.group(1) + "." + key);
                    }
                    return content;
                }));
            }
        };
    }

    /**
     * Log4j 1.x sets an option as a bean property, so the first letter of each part may be either case.
     */
    private boolean sameOption(String name) {
        String[] parts = name.split("\\.", -1);
        String[] expected = option.split("\\.", -1);
        if (parts.length != expected.length) {
            return false;
        }
        for (int i = 0; i < parts.length; i++) {
            if (parts[i].isEmpty() || !parts[i].substring(1).equals(expected[i].substring(1)) ||
                Character.toLowerCase(parts[i].charAt(0)) != Character.toLowerCase(expected[i].charAt(0))) {
                return false;
            }
        }
        return true;
    }
}
