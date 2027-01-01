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
import org.openrewrite.marker.Markers;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.stream.Collectors.joining;

/**
 * The last step of the conversion of a {@code log4j.properties}. What the steps before it left unconverted would make
 * Log4j 2 report errors, or even reject the whole file, so it is commented out under a {@code TODO}.
 */
@EqualsAndHashCode(callSuper = false)
@Value
public class CommentOutUnconvertedLog4j1Settings extends Recipe {

    private static final String TODO = " TODO Migrate to Log4j 2: ";
    private static final Pattern APPENDER_KEY = Pattern.compile("(?:log4j\\.)?appender\\.([^.]+)(\\..*)?");
    /**
     * The keys that declare an appender: its Log4j 1 class, or any of its Log4j 2 settings.
     */
    private static final Pattern APPENDER_DECLARATION = Pattern.compile("log4j\\.appender\\.([^.]+)|appender\\.([^.]+)\\..+");
    private static final Pattern FILTER_KEY = Pattern.compile("log4j\\.appender\\.([^.]+)\\.filter\\.([^.]+)(\\..+)?");
    private static final Pattern LOGGER_VALUE_KEY = Pattern.compile("rootLogger|logger\\.[^.]+");
    private static final Pattern WHOLE_VARIABLE = Pattern.compile("\\$\\{sys:([^}:]+)(?::-[^}]*)?}");
    private static final Pattern APPENDER_REF_KEY = Pattern.compile("(rootLogger|logger\\.[^.]+)\\.appenderRef\\.[^.]+\\.ref");

    String displayName = "Comment out unconverted Log4j 1.x settings";

    String description = "Comments out, under a `TODO`, the settings of a `log4j.properties` that were not converted to " +
                         "Log4j 2.x: any `log4j.*` key left, every appender without a Log4j 2.x type, a file appender " +
                         "without a file or that writes the file of an appender of another type, and a layout " +
                         "that is still a Log4j 1.x class. A logger no longer refers to an appender that was commented " +
                         "out or that the file doesn't declare.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Map<String, String> values = new HashMap<>();
                Set<String> appenderIds = new LinkedHashSet<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        Properties.Entry entry = (Properties.Entry) content;
                        values.put(entry.getKey(), entry.getValue().getText().trim());
                        Matcher m = APPENDER_DECLARATION.matcher(entry.getKey());
                        if (m.matches()) {
                            appenderIds.add(m.group(1) == null ? m.group(2) : m.group(1));
                        }
                    }
                }

                Map<String, String> unconvertedAppenders = new HashMap<>();
                Set<String> appenderNames = new HashSet<>();
                Map<String, String> fileWriters = new HashMap<>();
                for (String id : appenderIds) {
                    String type = values.get("appender." + id + ".type");
                    String name = values.get("appender." + id + ".name");
                    String fileName = values.getOrDefault("appender." + id + ".fileName", "");
                    String fileWriter = fileWriters.get(fileName);
                    if (type == null || type.contains(".") || name == null) {
                        String log4j1Class = values.get("log4j.appender." + id);
                        unconvertedAppenders.put(id, log4j1Class == null ?
                                "The appender " + id + " has no Log4j 2 type" :
                                "The appender " + id + " of class " + log4j1Class + " has no Log4j 2 counterpart");
                    } else if (type.endsWith("File") && fileName.isEmpty()) {
                        unconvertedAppenders.put(id, "The appender " + id + " has no File, so Log4j 1 wrote nothing");
                    } else if (fileWriter != null && !type.equals(values.get("appender." + fileWriter + ".type"))) {
                        unconvertedAppenders.put(id, "The appender " + id + " writes the file of " + fileWriter +
                                                     ", which Log4j 2 allows only for appenders of the same type");
                    } else {
                        appenderNames.add(name);
                        if (!fileName.isEmpty()) {
                            fileWriters.putIfAbsent(fileName, id);
                        }
                    }
                }

                // A logger value held in a variable, as in rootLogger=${sys:root.logger}, names its appenders in the property
                Set<String> loggerValueProperties = new HashSet<>();
                for (Map.Entry<String, String> value : values.entrySet()) {
                    Matcher m = WHOLE_VARIABLE.matcher(value.getValue());
                    if (LOGGER_VALUE_KEY.matcher(value.getKey()).matches() && m.matches()) {
                        loggerValueProperties.add("property." + m.group(1));
                    }
                }

                List<Properties.Content> result = new ArrayList<>();
                String lastReason = null;
                for (Properties.Content content : file.getContent()) {
                    if (!(content instanceof Properties.Entry)) {
                        result.add(content);
                        lastReason = null;
                        continue;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    String reason = reason(entry.getKey(), values, unconvertedAppenders);
                    if (reason == null && APPENDER_REF_KEY.matcher(entry.getKey()).matches() &&
                        !appenderNames.contains(entry.getValue().getText().trim())) {
                        reason = "Log4j 2 has no appender " + entry.getValue().getText().trim();
                    }
                    if (reason == null) {
                        Properties.Entry changed = removeMissingAppenders(entry,
                                loggerValueProperties.contains(entry.getKey()), appenderNames, result);
                        result.add(changed);
                        lastReason = null;
                        continue;
                    }
                    String prefix = entry.getPrefix();
                    if (!reason.equals(lastReason)) {
                        result.add(comment(prefix, TODO + reason));
                        prefix = "\n";
                    }
                    result.add(comment(prefix, " " + entry.getKey() + "=" + entry.getValue().getText()));
                    lastReason = reason;
                }
                return result.equals(file.getContent()) ? file : file.withContent(result);
            }
        };
    }

    private static @Nullable String reason(String key, Map<String, String> values, Map<String, String> unconvertedAppenders) {
        Matcher m = APPENDER_KEY.matcher(key);
        if (m.matches()) {
            String appenderReason = unconvertedAppenders.get(m.group(1));
            if (appenderReason != null) {
                return appenderReason;
            }
            String layoutType = values.get("appender." + m.group(1) + ".layout.type");
            if (key.startsWith("appender." + m.group(1) + ".layout.") && layoutType != null && layoutType.contains(".")) {
                return "The layout " + layoutType + " of the appender " + m.group(1) + " has no Log4j 2 counterpart";
            }
            if (key.startsWith("appender." + m.group(1) + ".layout.") && "Null".equals(values.get("appender." + m.group(1) + ".type"))) {
                return "Log4j 2's Null appender " + m.group(1) + " has no layout";
            }
        }
        Matcher filter = FILTER_KEY.matcher(key);
        if (filter.matches()) {
            String id = filter.group(1);
            long filters = values.keySet().stream().filter(k -> k.matches("log4j\\.appender\\." + Pattern.quote(id) + "\\.filter\\.[^.]+") ||
                                                                k.startsWith("appender." + id + ".filter.") && k.endsWith(".type")).count();
            return filters == 1 ?
                    "The filter " + filter.group(2) + " of the appender " + id + " of class " +
                    values.get("log4j.appender." + id + ".filter." + filter.group(2)) + " has no Log4j 2 counterpart" :
                    "Log4j 2 properties can't keep the order in which Log4j 1 applies the threshold and filters of the appender " + id;
        }
        if (key.startsWith("log4j.")) {
            return key + " has no Log4j 2 counterpart";
        }
        return null;
    }

    /**
     * Log4j 2 reports an error for a logger that names an appender it doesn't have.
     */
    private static Properties.Entry removeMissingAppenders(Properties.Entry entry, boolean loggerValueProperty,
                                                           Set<String> appenderNames, List<Properties.Content> result) {
        String value = entry.getValue().getText();
        if (!loggerValueProperty && !LOGGER_VALUE_KEY.matcher(entry.getKey()).matches() ||
            WHOLE_VARIABLE.matcher(value.trim()).matches() || !value.contains(",")) {
            return entry;
        }
        List<String> tokens = new ArrayList<>(Arrays.asList(value.split(",")));
        List<String> missing = new ArrayList<>();
        for (Iterator<String> it = tokens.subList(1, tokens.size()).iterator(); it.hasNext(); ) {
            String appender = it.next().trim();
            if (!appenderNames.contains(appender) && !appender.contains("${")) {
                missing.add(appender);
                it.remove();
            }
        }
        if (missing.isEmpty()) {
            return entry;
        }
        result.add(comment(entry.getPrefix(), TODO + entry.getKey() + " no longer refers to " + String.join(", ", missing) +
                                               ", which Log4j 2 doesn't have"));
        String level = tokens.get(0).trim();
        String refs = tokens.subList(1, tokens.size()).stream().map(String::trim).collect(joining(", "));
        return entry.withPrefix("\n")
                .withValue(entry.getValue().withText(refs.isEmpty() ? level : level + ", " + refs));
    }

    private static Properties.Comment comment(String prefix, String message) {
        return new Properties.Comment(Tree.randomId(), prefix, Markers.EMPTY, Properties.Comment.Delimiter.HASH_TAG, message);
    }
}
