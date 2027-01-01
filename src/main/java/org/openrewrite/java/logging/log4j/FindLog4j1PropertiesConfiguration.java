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
import org.openrewrite.marker.SearchResult;
import org.openrewrite.properties.PropertiesVisitor;
import org.openrewrite.properties.tree.Properties;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

@EqualsAndHashCode(callSuper = false)
@Value
public class FindLog4j1PropertiesConfiguration extends ScanningRecipe<Set<Path>> {

    /**
     * A Log4j 2 configuration, or the {@code log4j.xml} that Log4j 1 reads before {@code log4j.properties}.
     */
    private static final Pattern TAKES_PRECEDENCE = Pattern.compile("log4j2(-test)?\\.(properties|xml|ya?ml|json|jsn)|log4j\\.xml");

    String displayName = "Find Log4j 1.x `log4j.properties` files";

    String description = "Finds the `log4j.properties` files that configure Log4j 1.x. A file is left out when the same " +
                         "directory holds a Log4j 2.x configuration, which converting it would override, or a `log4j.xml`, " +
                         "which Log4j 1.x reads instead.";

    @Override
    public Set<Path> getInitialValue(ExecutionContext ctx) {
        return new HashSet<>();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Set<Path> directoriesToSkip) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile) {
                    Path path = ((SourceFile) tree).getSourcePath();
                    if (TAKES_PRECEDENCE.matcher(path.getFileName().toString()).matches()) {
                        directoriesToSkip.add(directory(path));
                    }
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Set<Path> directoriesToSkip) {
        return new PropertiesVisitor<ExecutionContext>() {
            @Override
            public Properties visitFile(Properties.File file, ExecutionContext ctx) {
                Path path = file.getSourcePath();
                if (!"log4j.properties".equals(path.getFileName().toString()) || directoriesToSkip.contains(directory(path))) {
                    return file;
                }
                for (Properties.Content content : file.getContent()) {
                    if (content instanceof Properties.Entry && isLog4j1Key(((Properties.Entry) content).getKey())) {
                        return SearchResult.found(file);
                    }
                }
                return file;
            }
        };
    }

    private static boolean isLog4j1Key(String key) {
        return key.startsWith("log4j.rootLogger") || key.startsWith("log4j.rootCategory") ||
               key.startsWith("log4j.appender.") || key.startsWith("log4j.logger.") || key.startsWith("log4j.category.");
    }

    private static Path directory(Path path) {
        Path parent = path.getParent();
        return parent == null ? path.getFileSystem().getPath("") : parent;
    }
}
