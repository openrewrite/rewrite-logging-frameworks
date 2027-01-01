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

import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class EscapeLog4j1PatternLayoutBraces extends Recipe {

    private static final Pattern LAYOUT = Pattern.compile("log4j\\.appender\\.([^.]+)\\.layout");
    private static final Pattern CONVERSION_PATTERN = Pattern.compile("log4j\\.appender\\.([^.]+)\\.layout\\.[Cc]onversionPattern");

    /**
     * A conversion with its format modifier, and the one option that {@code c}, {@code C}, {@code d} and {@code X} take.
     */
    private static final Pattern CONVERSION = Pattern.compile("%%|%-?\\d*(?:\\.\\d+)?(?:([cCdX])(\\{[^}]*})?|[a-zA-Z])");

    String displayName = "Escape the braces that Log4j 1.x's `PatternLayout` prints";

    String description = "In a `log4j.properties`, escapes a `{` that follows a conversion of a " +
                         "`org.apache.log4j.PatternLayout`, as in `%p{%F:%L}`, when the conversion takes no option or " +
                         "already has its option. Log4j 1.x prints such a brace as text, where Log4j 2.x reads it as an " +
                         "option and rejects the pattern.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Set<String> patternLayouts = new HashSet<>();
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry) {
                        Properties.Entry entry = (Properties.Entry) content;
                        Matcher m = LAYOUT.matcher(entry.getKey());
                        if (m.matches() && "org.apache.log4j.PatternLayout".equals(entry.getValue().getText().trim())) {
                            patternLayouts.add(m.group(1));
                        }
                    }
                }
                return file.withContent(ListUtils.map(file.getContent(), content -> {
                    if (!(content instanceof Properties.Entry)) {
                        return content;
                    }
                    Properties.Entry entry = (Properties.Entry) content;
                    Matcher m = CONVERSION_PATTERN.matcher(entry.getKey());
                    if (!m.matches() || !patternLayouts.contains(m.group(1))) {
                        return content;
                    }
                    String escaped = escape(entry.getValue().getText());
                    return escaped.equals(entry.getValue().getText()) ? content : entry.withValue(entry.getValue().withText(escaped));
                }));
            }
        };
    }

    private static String escape(String pattern) {
        StringBuilder escaped = new StringBuilder();
        Matcher m = CONVERSION.matcher(pattern);
        int end = 0;
        while (m.find()) {
            escaped.append(pattern, end, m.end());
            end = m.end();
            if (!"%%".equals(m.group()) && end < pattern.length() && pattern.charAt(end) == '{' &&
                (m.group(1) == null || m.group(2) != null)) {
                // A backslash, which the properties file escapes in turn
                escaped.append("\\\\");
            }
        }
        return escaped.append(pattern.substring(end)).toString();
    }
}
