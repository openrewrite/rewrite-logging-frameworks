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
import org.openrewrite.Recipe;
import org.openrewrite.Tree;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class ChangeLog4j1Loggers extends Recipe {

    private static final Pattern LOGGER = Pattern.compile("log4j\\.(logger|category|additivity)\\.(.+)");
    private static final Pattern UNSET_VARIABLE = Pattern.compile("\\$\\{sys:([^}:]+):-}");
    private static final Set<String> LEVELS = new HashSet<>(Arrays.asList("OFF", "FATAL", "ERROR", "WARN", "INFO", "DEBUG", "TRACE", "ALL"));

    String displayName = "Change Log4j 1.x loggers to Log4j 2.x loggers";

    String description = "In a `log4j.properties`, replaces `log4j.rootLogger=<level>, <appenders>` with Log4j 2.x's short " +
                         "form `rootLogger=<level>, <appenders>`, and `log4j.logger.<name>` or `log4j.category.<name>` with " +
                         "`logger.<id>=<level>, <appenders>` and `logger.<id>.name=<name>`, where the id is the name with `_` " +
                         "in place of each `.`. `log4j.additivity.<name>` of a declared logger becomes `logger.<id>.additivity`. " +
                         "As in Log4j 1.x, an " +
                         "empty level leaves the root at `DEBUG` and lets a logger inherit its level, and a level Log4j 1.x " +
                         "doesn't know is `DEBUG`. A level in a variable that isn't set falls back to the level the logger " +
                         "inherits.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Map<String, String> ids = new HashMap<>();
                Map<String, String> levels = new HashMap<>();
                boolean hasRootLogger = false;
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        String key = ((Properties.Entry) content).getKey();
                        hasRootLogger |= "log4j.rootLogger".equals(key);
                        Matcher m = LOGGER.matcher(key);
                        // Log4j 1 reads the additivity of declared loggers only
                        if (m.matches() && !"additivity".equals(m.group(1))) {
                            ids.computeIfAbsent(m.group(2), name -> uniqueId(name, ids.values()));
                            levels.put(m.group(2), ((Properties.Entry) content).getValue().getText().split(",", -1)[0].trim());
                        }
                    }
                }
                // Log4j 1 reads log4j.rootCategory only when there is no log4j.rootLogger
                String rootKey = hasRootLogger ? "log4j.rootLogger" : "log4j.rootCategory";
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry && rootKey.equals(((Properties.Entry) content).getKey())) {
                        levels.put("", ((Properties.Entry) content).getValue().getText().split(",", -1)[0].trim());
                    }
                }
                Set<String> declared = new HashSet<>();
                return file.withContent(ListUtils.flatMap(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    if (rootKey.equals(entry.getKey())) {
                        return loggerValue(entry.withKey("rootLogger"), true, "DEBUG");
                    }
                    Matcher m = LOGGER.matcher(entry.getKey());
                    if (!m.matches() || !ids.containsKey(m.group(2))) {
                        return content;
                    }
                    String name = m.group(2);
                    String id = "logger." + ids.get(name);
                    List<Properties.Entry> changed = "additivity".equals(m.group(1)) ?
                            Collections.singletonList(entry.withKey(id + ".additivity")) :
                            loggerValue(entry.withKey(id), false, inheritedLevel(name, levels));
                    if (!declared.add(name)) {
                        return changed;
                    }
                    List<Properties.Entry> withName = new ArrayList<>();
                    withName.add(entry.withKey(id + ".name").withValue(entry.getValue().withId(Tree.randomId()).withText(name)));
                    for (Properties.Entry e : changed) {
                        withName.add(e.withId(Tree.randomId()).withPrefix("\n"));
                    }
                    return withName;
                }));
            }
        };
    }

    /**
     * The short form {@code <level>, <appenders>}, or for a logger that inherits its level, which the short form can't
     * express, one {@code appenderRef} entry per appender.
     */
    private static List<Properties.Entry> loggerValue(Properties.Entry entry, boolean root, String inheritedLevel) {
        String value = entry.getValue().getText();
        String[] tokens = value.split(",", -1);
        List<String> appenders = new ArrayList<>();
        for (int i = 1; i < tokens.length; i++) {
            if (!tokens[i].trim().isEmpty()) {
                appenders.add(tokens[i].trim());
            }
        }
        String level = level(tokens[0].trim(), root, inheritedLevel);
        if (level == null) {
            List<Properties.Entry> refs = new ArrayList<>();
            for (String appender : appenders) {
                refs.add(entry.withId(Tree.randomId()).withPrefix(refs.isEmpty() ? entry.getPrefix() : "\n")
                        .withKey(entry.getKey() + ".appenderRef." + appender.replace('.', '_') + ".ref")
                        .withValue(entry.getValue().withId(Tree.randomId()).withText(appender)));
            }
            return refs;
        }
        String shortForm = appenders.isEmpty() ? level : level + ", " + String.join(", ", appenders);
        return Collections.singletonList(shortForm.equals(value) ? entry : entry.withValue(entry.getValue().withText(shortForm)));
    }

    /**
     * The level as Log4j 1 reads it, or null for a logger that inherits it. The root keeps {@code DEBUG} instead.
     */
    private static @Nullable String level(String level, boolean root, String inheritedLevel) {
        Matcher unsetVariable = UNSET_VARIABLE.matcher(level);
        if (unsetVariable.matches()) {
            // Log4j 1 reads an unset variable as empty
            return "${sys:" + unsetVariable.group(1) + ":-" + inheritedLevel + "}";
        }
        if (level.contains("${")) {
            return level;
        }
        if (level.isEmpty() || "INHERITED".equalsIgnoreCase(level) || "NULL".equalsIgnoreCase(level)) {
            return root ? "DEBUG" : null;
        }
        // A custom level class, as in TRACE#org.apache.log4j.xml.XLevel, keeps the level's name
        String name = level.contains("#") ? level.substring(0, level.indexOf('#')) : level;
        return LEVELS.contains(name.toUpperCase(Locale.ROOT)) ? name : "DEBUG";
    }

    /**
     * The level a logger inherits from the closest ancestor the file gives a level, or from the root.
     */
    private static String inheritedLevel(String name, Map<String, String> levels) {
        for (String parent = name; !parent.isEmpty(); ) {
            parent = parent.contains(".") ? parent.substring(0, parent.lastIndexOf('.')) : "";
            String level = levels.get(parent);
            if (level != null && !level.isEmpty() && !level.contains("${") &&
                !"INHERITED".equalsIgnoreCase(level) && !"NULL".equalsIgnoreCase(level)) {
                return level(level, parent.isEmpty(), "DEBUG");
            }
        }
        return "DEBUG";
    }

    private static String uniqueId(String name, Collection<String> taken) {
        String id = name.replace('.', '_');
        String unique = id;
        for (int i = 2; taken.contains(unique); i++) {
            unique = id + "_" + i;
        }
        return unique;
    }
}
