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

import java.util.List;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class RemoveTrailingWhitespaceFromLog4j1Values extends Recipe {

    private static final Pattern TRAILING = Pattern.compile("^[ \\t]+(?=\\r?\\n|$)");
    private static final Pattern CONVERSION_PATTERN = Pattern.compile("log4j\\.appender\\.[^.]+\\.layout\\.[Cc]onversionPattern");

    String displayName = "Remove trailing whitespace from Log4j 1.x settings";

    String description = "Removes the spaces and tabs at the end of each line of a `log4j.properties`. Log4j 1.x trims " +
                         "the class names, levels and appender names it reads, but Log4j 2.x reads `Console ` as a plugin " +
                         "that doesn't exist. The whitespace at the end of a pattern is kept, since Log4j 1.x prints it.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                // The whitespace at the end of a line is the start of what follows it, and Log4j 1 prints it in a pattern
                List<Properties.Content> content = file.getContent();
                Properties.File f = file.withContent(ListUtils.map(content, (i, c) -> i > 0 && isPattern(content.get(i - 1)) ?
                        c : (Properties.Content) c.withPrefix(TRAILING.matcher(c.getPrefix()).replaceFirst(""))));
                return content.isEmpty() || !isPattern(content.get(content.size() - 1)) ?
                        f.withEof(TRAILING.matcher(f.getEof()).replaceFirst("")) : f;
            }
        };
    }

    private static boolean isPattern(Properties.Content content) {
        return content instanceof Properties.Entry &&
               CONVERSION_PATTERN.matcher(((Properties.Entry) content).getKey()).matches();
    }
}
