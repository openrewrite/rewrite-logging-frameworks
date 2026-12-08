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
public class AddLog4j2ComponentType extends Recipe {

    private static final Pattern APPENDER_KEY = Pattern.compile("appender\\.([^.]+)\\.(.+)");

    @Option(displayName = "Component",
            description = "The key of the component, after `appender.<name>.`.",
            example = "policies.size")
    String component;

    @Option(displayName = "Type",
            description = "The plugin name of the component.",
            example = "SizeBasedTriggeringPolicy")
    String type;

    @Option(displayName = "Attributes",
            description = "Attributes, as `key=value` separated by commas, that the component gets along with its type.",
            example = "fileIndex=min",
            required = false)
    @Nullable
    String attributes;

    String displayName = "Add the type of a Log4j 2.x appender component";

    String description = "In a `log4j2.properties` converted from Log4j 1.x, adds `appender.<name>.<component>.type=<type>` " +
                         "to each appender that has settings of the component but no type for it, which Log4j 2.x requires.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        String prefix = component + ".";
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Set<String> keys = new HashSet<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        keys.add(((Properties.Entry) content).getKey());
                    }
                }
                Set<String> typed = new HashSet<>();
                return file.withContent(ListUtils.flatMap(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    Matcher m = APPENDER_KEY.matcher(entry.getKey());
                    if (!m.matches() || !m.group(2).startsWith(prefix)) {
                        return content;
                    }
                    String componentKey = "appender." + m.group(1) + "." + component;
                    if (keys.contains(componentKey + ".type") || !typed.add(componentKey)) {
                        return content;
                    }
                    List<Properties.Content> entries = new ArrayList<>();
                    entries.add(entry.withKey(componentKey + ".type").withValue(entry.getValue().withId(Tree.randomId()).withText(type)));
                    if (attributes != null) {
                        for (String attribute : attributes.split(",")) {
                            String[] kv = attribute.split("=", 2);
                            entries.add(entry.withId(Tree.randomId()).withPrefix("\n").withKey(componentKey + "." + kv[0].trim())
                                    .withValue(entry.getValue().withId(Tree.randomId()).withText(kv[1].trim())));
                        }
                    }
                    entries.add(entry.withId(Tree.randomId()).withPrefix("\n"));
                    return entries;
                }));
            }
        };
    }
}
