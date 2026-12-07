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
import org.openrewrite.internal.StringUtils;
import org.openrewrite.java.logging.log4j.table.UnmigratedLog4j1Configuration;
import org.openrewrite.properties.PropertiesParser;
import org.openrewrite.properties.tree.Properties;
import org.openrewrite.xml.XmlParser;
import org.openrewrite.xml.tree.Content;
import org.openrewrite.xml.tree.Xml;

import java.nio.file.Path;
import java.util.function.BiConsumer;

@EqualsAndHashCode(callSuper = false)
@Value
public class MigrateLog4j1ConfigurationFiles extends ScanningRecipe<Log4j1ConfigurationFiles> {

    transient UnmigratedLog4j1Configuration unmigrated = new UnmigratedLog4j1Configuration(this);

    String displayName = "Convert Log4j 1.x configuration files to Log4j 2.x";

    String description = "Log4j 2.x ignores Log4j 1.x configuration files, so a project migrated to Log4j 2.x silently loses its " +
                         "logging configuration. Converts `log4j.properties` to `log4j2.properties` and `log4j.xml` to `log4j2.xml`, " +
                         "and a Log4j 1.x configuration of any other name in place. Converts the console, file, rolling file, " +
                         "daily rolling file, null, async and syslog appenders, the pattern, simple, TTCC and HTML layouts, the " +
                         "level, level range, string match and deny-all filters, appender thresholds, loggers, levels, additivity " +
                         "and `${...}` variables, following the mapping of Log4j's `log4j-1.2-api`. Only plugins of `log4j-core` " +
                         "are used, so the result does not need the `log4j-1.2-api` bridge. What has no Log4j 2.x equivalent is " +
                         "kept in a `TODO` comment and listed in a data table. A file is left alone when Log4j 2.x configuration " +
                         "already exists beside it.";

    @Override
    public Log4j1ConfigurationFiles getInitialValue(ExecutionContext ctx) {
        return new Log4j1ConfigurationFiles();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Log4j1ConfigurationFiles acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile) {
                    acc.scan((SourceFile) tree, ctx);
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Log4j1ConfigurationFiles acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile) || !acc.isLog4j1(((SourceFile) tree).getSourcePath())) {
                    return tree;
                }
                SourceFile sourceFile = (SourceFile) tree;
                Path path = sourceFile.getSourcePath();
                String skipReason = acc.skipReason(path);
                if (skipReason != null) {
                    unmigrated.insertRow(ctx, new UnmigratedLog4j1Configuration.Row(path.toString(), path.getFileName().toString(), skipReason));
                    return tree;
                }
                Path target = Log4j1ConfigurationFiles.target(path);
                BiConsumer<String, String> issues = (setting, reason) ->
                        unmigrated.insertRow(ctx, new UnmigratedLog4j1Configuration.Row(target.toString(), setting, reason));
                if (sourceFile instanceof Properties.File) {
                    Properties.File file = (Properties.File) sourceFile;
                    Log4j2Config config = Log4j1PropertiesReader.read(file, issues);
                    config.fitPropertiesFormat(issues);
                    config.monitorInterval = acc.monitorInterval(path);
                    return PropertiesParser.builder().build()
                            .parse(ctx, endLikeOriginal(file, config.toProperties()))
                            .findFirst()
                            .map(converted -> replace(file, converted, target))
                            .orElse(file);
                }
                Xml.Document document = (Xml.Document) sourceFile;
                Log4j2Config config = Log4j1XmlReader.read(document, issues);
                config.monitorInterval = acc.monitorInterval(path);
                String converted = endLikeOriginal(document, config.toXml(prolog(document), indent(document)));
                return XmlParser.builder().build()
                        .parse(ctx, converted)
                        .findFirst()
                        .map(parsed -> replace(document, parsed, target))
                        .orElse(document);
            }
        };
    }

    /**
     * Ends the converted text with a line break exactly when the original file does.
     */
    private static String endLikeOriginal(SourceFile original, String converted) {
        String text = converted.replaceAll("\\s+$", "");
        return original.printAll().endsWith("\n") ? text + "\n" : text;
    }

    /**
     * The converted file in place of the original, under its new name.
     */
    private static SourceFile replace(SourceFile original, SourceFile converted, Path target) {
        SourceFile replaced = converted
                .withSourcePath(target)
                .withCharset(original.getCharset() == null ? converted.getCharset() : original.getCharset())
                .withFileAttributes(original.getFileAttributes());
        return replaced.<SourceFile>withId(original.getId()).withMarkers(original.getMarkers());
    }

    /**
     * The XML declaration of the original file, without its {@code DOCTYPE} for {@code log4j.dtd}.
     */
    private static String prolog(Xml.Document document) {
        Xml.XmlDecl xmlDecl = document.getProlog().getXmlDecl();
        if (xmlDecl == null) {
            return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n";
        }
        return Log4j1XmlReader.print(xmlDecl).trim() + "\n";
    }

    private static String indent(Xml.Document document) {
        if (document.getRoot().getContent() != null) {
            for (Content content : document.getRoot().getContent()) {
                if (content instanceof Xml.Tag) {
                    String prefix = ((Xml.Tag) content).getPrefix();
                    String indent = prefix.substring(prefix.lastIndexOf('\n') + 1);
                    if (!indent.isEmpty() && StringUtils.isBlank(indent)) {
                        return indent;
                    }
                }
            }
        }
        return "    ";
    }
}
