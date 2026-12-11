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
public class AddLog4j2RollingFilePattern extends Recipe {

    private static final Pattern FILE_NAME = Pattern.compile("appender\\.([^.]+)\\.fileName");
    private static final Pattern TRAILING = Pattern.compile("^[ \\t]+(?=\\r?\\n|$)");
    private static final Pattern DATE_PATTERN = Pattern.compile("log4j\\.appender\\.([^.]+)\\.[Dd]atePattern");

    String displayName = "Add the file pattern of a Log4j 2.x rolling file appender";

    String description = "In a `log4j.properties`, adds the `filePattern` that Log4j 2.x's `RollingFile` appender requires. " +
                         "For a Log4j 1.x `DatePattern` it is the file name followed by `%d{<DatePattern>}`, with a " +
                         "`TimeBasedTriggeringPolicy`, as `DailyRollingFileAppender` named its backups. Otherwise it is the " +
                         "file name followed by `.%i`, as `RollingFileAppender` numbered them. An appender without a file name " +
                         "is left as it is, since Log4j 1.x wrote nothing with it.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Map<String, String> values = new HashMap<>();
                Map<String, String> datePatterns = new HashMap<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        Properties.Entry entry = (Properties.Entry) content;
                        values.put(entry.getKey(), entry.getValue().getText().trim());
                        Matcher m = DATE_PATTERN.matcher(entry.getKey());
                        if (m.matches()) {
                            datePatterns.put(m.group(1), entry.getValue().getText().trim());
                        }
                    }
                }
                String[] removedPrefix = {""};
                Properties.File f = file.withContent(ListUtils.flatMap(file.getContent(), content -> {
                    if (!removedPrefix[0].isEmpty()) {
                        // The whitespace at the end of the line before a removed entry, which Log4j 1 prints in a pattern
                        content = (Properties.Content) content.withPrefix(removedPrefix[0] + content.getPrefix());
                        removedPrefix[0] = "";
                    }
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    Matcher dateMatcher = DATE_PATTERN.matcher(entry.getKey());
                    if (dateMatcher.matches() && isRollingFile(dateMatcher.group(1), values) &&
                        !values.getOrDefault("appender." + dateMatcher.group(1) + ".fileName", "").isEmpty()) {
                        // The date pattern is part of the file pattern now
                        Matcher trailing = TRAILING.matcher(entry.getPrefix());
                        removedPrefix[0] = trailing.find() ? trailing.group() : "";
                        return null;
                    }
                    Matcher m = FILE_NAME.matcher(entry.getKey());
                    if (!m.matches() || !isRollingFile(m.group(1), values) || entry.getValue().getText().trim().isEmpty()) {
                        return content;
                    }
                    String prefix = "appender." + m.group(1) + ".";
                    String datePattern = datePatterns.get(m.group(1));
                    List<Properties.Entry> entries = new ArrayList<>();
                    entries.add(entry);
                    // A % of the file name is text, where the file pattern reads it as the start of a conversion
                    entries.add(add(entry, prefix + "filePattern", entry.getValue().getText().trim().replace("%", "%%") +
                                                                  (datePattern == null ? ".%i" : "%d{" + datePattern + "}")));
                    if (datePattern != null) {
                        entries.add(add(entry, prefix + "policies.time.type", "TimeBasedTriggeringPolicy"));
                    }
                    return entries;
                }));
                return f.withEof(removedPrefix[0] + f.getEof());
            }
        };
    }

    private static boolean isRollingFile(String id, Map<String, String> values) {
        return "RollingFile".equals(values.get("appender." + id + ".type")) &&
               !values.containsKey("appender." + id + ".filePattern");
    }

    private static Properties.Entry add(Properties.Entry like, String key, String value) {
        return like.withId(Tree.randomId()).withPrefix("\n").withKey(key)
                .withValue(like.getValue().withId(Tree.randomId()).withText(value));
    }
}
