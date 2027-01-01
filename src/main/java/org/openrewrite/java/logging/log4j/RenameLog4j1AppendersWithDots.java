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
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;

import java.util.*;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class RenameLog4j1AppendersWithDots extends Recipe {

    private static final Pattern LOGGER = Pattern.compile("log4j\\.(rootLogger|rootCategory|logger\\..+|category\\..+)");

    String displayName = "Rename Log4j 1.x appenders whose names contain dots";

    String description = "In a `log4j.properties`, replaces each `.` with `_` in the name of an appender that a logger " +
                         "refers to, as in `log4j.appender.system.out`, in the appender's settings and in the loggers. " +
                         "Log4j 2.x reads the part of a key up to the first `.` after `appender.` as the appender.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Set<String> keys = new HashSet<>();
                Set<String> referenced = new HashSet<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        Properties.Entry entry = (Properties.Entry) content;
                        keys.add(entry.getKey());
                        if (LOGGER.matcher(entry.getKey()).matches()) {
                            for (String token : entry.getValue().getText().split(",")) {
                                referenced.add(token.trim());
                            }
                        }
                    }
                }
                // Longest first, so that a.b.c is renamed before a.b
                Map<String, String> renames = new TreeMap<>(Comparator.comparing(String::length).reversed().thenComparing(name -> name));
                for (String name : referenced) {
                    String renamed = name.replace('.', '_');
                    if (name.contains(".") && keys.contains("log4j.appender." + name) && !keys.contains("log4j.appender." + renamed)) {
                        renames.put(name, renamed);
                    }
                }
                if (renames.isEmpty()) {
                    return file;
                }
                return file.withContent(ListUtils.map(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    if (LOGGER.matcher(entry.getKey()).matches()) {
                        String[] tokens = entry.getValue().getText().split(",", -1);
                        boolean changed = false;
                        for (int i = 1; i < tokens.length; i++) {
                            String renamed = renames.get(tokens[i].trim());
                            if (renamed != null) {
                                tokens[i] = tokens[i].replace(tokens[i].trim(), renamed);
                                changed = true;
                            }
                        }
                        return changed ? entry.withValue(entry.getValue().withText(String.join(",", tokens))) : entry;
                    }
                    for (Map.Entry<String, String> rename : renames.entrySet()) {
                        String key = "log4j.appender." + rename.getKey();
                        if (entry.getKey().equals(key) || entry.getKey().startsWith(key + ".")) {
                            return entry.withKey("log4j.appender." + rename.getValue() + entry.getKey().substring(key.length()));
                        }
                    }
                    return entry;
                }));
            }
        };
    }
}
