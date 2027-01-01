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

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class ChangeLog4j1FilterClass extends Recipe {

    private static final Pattern FILTER = Pattern.compile("log4j\\.appender\\.([^.]+)\\.filter\\.([^.]+)");
    private static final Pattern THRESHOLD = Pattern.compile("(?:log4j\\.appender\\.([^.]+)\\.[Tt]hreshold|appender\\.([^.]+)\\.filter\\..+)");

    @Option(displayName = "Log4j 1.x filter class",
            description = "The fully qualified name of the Log4j 1.x filter class.",
            example = "org.apache.log4j.varia.LevelMatchFilter")
    String log4j1Class;

    @Option(displayName = "Log4j 2.x filter type",
            description = "The plugin name of the Log4j 2.x filter.",
            example = "LevelMatchFilter")
    String type;

    @Option(displayName = "Attributes",
            description = "Attributes, as `key=value` separated by commas, that the filter gets along with its type.",
            example = "onMismatch=NEUTRAL",
            required = false)
    @Nullable
    String attributes;

    String displayName = "Change a Log4j 1.x filter class to a Log4j 2.x filter type";

    String description = "In a `log4j.properties`, replaces `log4j.appender.<name>.filter.<id>=<class>` with " +
                         "`appender.<name>.filter.<id>.type=<type>` when it is the appender's only filter and the appender " +
                         "has no threshold. Log4j 1.x applies the threshold and then each filter in turn, an order that the " +
                         "Log4j 2.x properties format can't keep for several filters of an appender. The filter's options " +
                         "are left as they are.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Map<String, Integer> filters = new HashMap<>();
                Set<String> thresholds = new HashSet<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        String key = ((Properties.Entry) content).getKey();
                        Matcher filter = FILTER.matcher(key);
                        if (filter.matches()) {
                            filters.merge(filter.group(1), 1, Integer::sum);
                        }
                        Matcher threshold = THRESHOLD.matcher(key);
                        if (threshold.matches()) {
                            thresholds.add(threshold.group(1) == null ? threshold.group(2) : threshold.group(1));
                        }
                    }
                }
                return file.withContent(ListUtils.flatMap(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    Matcher m = FILTER.matcher(entry.getKey());
                    if (!m.matches() || !log4j1Class.equals(entry.getValue().getText().trim()) ||
                        filters.get(m.group(1)) != 1 || thresholds.contains(m.group(1))) {
                        return content;
                    }
                    String filterKey = "appender." + m.group(1) + ".filter." + m.group(2);
                    List<Properties.Content> entries = new ArrayList<>();
                    entries.add(entry.withKey(filterKey + ".type").withValue(entry.getValue().withText(type)));
                    if (attributes != null) {
                        for (String attribute : attributes.split(",")) {
                            String[] kv = attribute.split("=", 2);
                            entries.add(entry.withId(Tree.randomId()).withPrefix("\n").withKey(filterKey + "." + kv[0].trim())
                                    .withValue(entry.getValue().withId(Tree.randomId()).withText(kv[1].trim())));
                        }
                    }
                    return entries;
                }));
            }
        };
    }
}
