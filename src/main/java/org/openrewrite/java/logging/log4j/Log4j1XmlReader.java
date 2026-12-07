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

import org.jspecify.annotations.Nullable;
import org.openrewrite.Cursor;
import org.openrewrite.PrintOutputCapture;
import org.openrewrite.java.logging.log4j.Log4j2Config.Component;
import org.openrewrite.java.logging.log4j.Log4j2Config.LoggerConfig;
import org.openrewrite.java.logging.log4j.Log4j2Config.Note;
import org.openrewrite.xml.internal.XmlPrinter;
import org.openrewrite.xml.tree.Content;
import org.openrewrite.xml.tree.Misc;
import org.openrewrite.xml.tree.Xml;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Collections.singletonList;

/**
 * Reads a Log4j 1.x {@code log4j.xml} the way Log4j 1's {@code DOMConfigurator} does.
 */
final class Log4j1XmlReader {

    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|lt|gt|amp|quot|apos);");

    private Log4j1XmlReader() {
    }

    /**
     * Whether the document is a Log4j 1 configuration: a {@code <log4j:configuration>}, or the deprecated
     * {@code <configuration>} in Log4j 1's namespace or with Log4j 1's DTD. Logback also uses {@code <configuration>}.
     */
    static boolean isLog4j1(Xml.Document document) {
        Xml.Tag root = document.getRoot();
        if ("log4j:configuration".equals(root.getName())) {
            return true;
        }
        if (!"configuration".equals(root.getName())) {
            return false;
        }
        for (Xml.Attribute attribute : root.getAttributes()) {
            String key = attribute.getKeyAsString();
            if ("xmlns:log4j".equals(key) || "xmlns".equals(key) && attribute.getValueAsString().contains("jakarta.apache.org/log4j")) {
                return true;
            }
        }
        for (Misc misc : document.getProlog().getMisc()) {
            if (misc instanceof Xml.DocTypeDecl && print((Xml) misc).contains("log4j.dtd")) {
                return true;
            }
        }
        return false;
    }

    static Log4j2Config read(Xml.Document document, BiConsumer<String, String> issues) {
        Log4j1ToLog4j2Mapper mapper = new Log4j1ToLog4j2Mapper(issues);
        Log4j2Config config = new Log4j2Config();
        for (Misc misc : document.getProlog().getMisc()) {
            if (misc instanceof Xml.Comment) {
                config.header.add(commentText(((Xml.Comment) misc).getText()));
            }
        }

        Xml.Tag root = document.getRoot();
        String debug = attribute(root, "debug");
        String configDebug = attribute(root, "configDebug");
        if (debug != null && !"null".equals(debug) && !"false".equalsIgnoreCase(debug) ||
            configDebug != null && !"null".equals(configDebug) && !"false".equalsIgnoreCase(configDebug)) {
            config.status = "debug";
        }
        String threshold = attribute(root, "threshold");
        if (threshold != null && !threshold.isEmpty() && !"null".equals(threshold)) {
            String level = mapper.level(threshold, "threshold");
            if (level != null) {
                config.filters.add(new Component("ThresholdFilter", "threshold").attribute("level", level));
            }
        }
        String reset = attribute(root, "reset");
        if (reset != null && !"false".equalsIgnoreCase(reset)) {
            issues.accept("reset", "Log4j 2 has no counterpart of reset; every configuration replaces the previous one");
        }

        Map<String, Log4j1Element> appenders = new LinkedHashMap<>();
        Set<String> referenced = new LinkedHashSet<>();
        List<String> pending = new ArrayList<>();
        boolean rootSeen = false;
        for (Content content : root.getContent() == null ? Collections.<Content>emptyList() : root.getContent()) {
            if (content instanceof Xml.Comment) {
                pending.add(commentText(((Xml.Comment) content).getText()));
                continue;
            }
            if (!(content instanceof Xml.Tag)) {
                continue;
            }
            Xml.Tag tag = (Xml.Tag) content;
            switch (tag.getName()) {
                case "appender": {
                    Log4j1Element appender = appender(tag);
                    appender.comments.addAll(pending);
                    appenders.put(Objects.requireNonNull(appender.name), appender);
                    break;
                }
                case "logger":
                case "category": {
                    String name = attribute(tag, "name");
                    if (name == null) {
                        break;
                    }
                    LoggerConfig logger = config.logger(Log4j1ToLog4j2Mapper.variables(name));
                    logger.comments.addAll(pending);
                    if ("false".equalsIgnoreCase(attribute(tag, "additivity"))) {
                        logger.additivity = "false";
                    }
                    loggerChildren(tag, logger, false, mapper, issues, referenced);
                    break;
                }
                case "root":
                    rootSeen = true;
                    config.root.comments.addAll(pending);
                    loggerChildren(tag, config.root, true, mapper, issues, referenced);
                    break;
                default: {
                    String reason;
                    switch (tag.getName()) {
                        case "renderer":
                        case "throwableRenderer":
                            reason = "Log4j 2 has no renderers; format the object in a Message or layout instead";
                            break;
                        case "categoryFactory":
                        case "loggerFactory":
                            reason = "Log4j 2 has no logger factories";
                            break;
                        default:
                            reason = "Log4j 2 has no counterpart of <" + tag.getName() + ">";
                    }
                    issues.accept("<" + tag.getName() + ">", reason);
                    config.header.addAll(pending);
                    config.notes.add(new Note(reason, singletonList(print(tag))));
                }
            }
            pending.clear();
        }
        config.trailer.addAll(pending);
        if (config.root.level == null) {
            // Log4j 1's root logger is at DEBUG unless set otherwise, Log4j 2's at ERROR
            config.root.level = "DEBUG";
        }
        if (!rootSeen && config.root.comments.isEmpty()) {
            config.root.comments.add("Log4j 1's default root logger");
        }

        Log4j1PropertiesReader.convertAppenders(config, appenders, referenced, mapper, issues);
        return config;
    }

    private static void loggerChildren(Xml.Tag tag, LoggerConfig logger, boolean isRoot, Log4j1ToLog4j2Mapper mapper,
                                       BiConsumer<String, String> issues, Set<String> referenced) {
        String setting = isRoot ? "<root>" : "<logger name=\"" + logger.name + "\">";
        for (Xml.Tag child : tag.getChildren()) {
            switch (child.getName()) {
                case "level":
                case "priority": {
                    String value = attribute(child, "value");
                    if (attribute(child, "class") != null && !attribute(child, "class").isEmpty()) {
                        issues.accept(setting, "The custom level class " + attribute(child, "class") + " has no Log4j 2 equivalent");
                        logger.notes.add(new Note("Log4j 2 has no counterpart of the custom level class " + attribute(child, "class"),
                                singletonList(print(child))));
                    } else if (value != null) {
                        String level = mapper.level(value, setting);
                        if (level != null || !isRoot) {
                            logger.level = level;
                        }
                    }
                    break;
                }
                case "appender-ref": {
                    String ref = attribute(child, "ref");
                    if (ref != null && !logger.appenderRefs.contains(ref)) {
                        logger.appenderRefs.add(ref);
                        referenced.add(ref);
                    }
                    break;
                }
                default: {
                    String reason = "Log4j 2 has no counterpart of <" + child.getName() + "> in a logger";
                    issues.accept(setting, reason);
                    logger.notes.add(new Note(reason, singletonList(print(child))));
                }
            }
        }
    }

    private static Log4j1Element appender(Xml.Tag tag) {
        String original = print(tag);
        Log4j1Element appender = new Log4j1Element(attribute(tag, "class"), original);
        appender.name = attribute(tag, "name");
        if (appender.name == null) {
            appender.name = "";
        }
        appender.originalLines.add(original);
        for (Xml.Tag child : tag.getChildren()) {
            switch (child.getName()) {
                case "param":
                    param(appender, child);
                    break;
                case "layout":
                    appender.layout = element(child);
                    break;
                case "filter":
                    Log4j1Element filter = element(child);
                    filter.name = String.valueOf(appender.filters.size() + 1);
                    appender.filters.add(filter);
                    break;
                case "appender-ref":
                    String ref = attribute(child, "ref");
                    if (ref != null) {
                        appender.appenderRefs.add(ref);
                    }
                    break;
                default:
                    appender.unsupportedChildren.computeIfAbsent("<" + child.getName() + ">", k -> new ArrayList<>())
                            .add(print(child));
            }
        }
        return appender;
    }

    private static Log4j1Element element(Xml.Tag tag) {
        Log4j1Element element = new Log4j1Element(attribute(tag, "class"), print(tag));
        for (Xml.Tag child : tag.getChildren()) {
            if ("param".equals(child.getName())) {
                param(element, child);
            }
        }
        return element;
    }

    private static void param(Log4j1Element element, Xml.Tag param) {
        String name = attribute(param, "name");
        String value = attribute(param, "value");
        if (name != null && value != null) {
            element.param(name, value, print(param));
        }
    }

    private static @Nullable String attribute(Xml.Tag tag, String name) {
        for (Xml.Attribute attribute : tag.getAttributes()) {
            if (name.equals(attribute.getKeyAsString())) {
                return unescape(attribute.getValueAsString()).trim();
            }
        }
        return null;
    }

    static String unescape(String value) {
        if (value.indexOf('&') < 0) {
            return value;
        }
        Matcher m = ENTITY.matcher(value);
        StringBuffer s = new StringBuffer();
        while (m.find()) {
            String entity = m.group(1);
            String replacement;
            switch (entity) {
                case "lt":
                    replacement = "<";
                    break;
                case "gt":
                    replacement = ">";
                    break;
                case "amp":
                    replacement = "&";
                    break;
                case "quot":
                    replacement = "\"";
                    break;
                case "apos":
                    replacement = "'";
                    break;
                default:
                    int codePoint = entity.startsWith("#x") ?
                            Integer.parseInt(entity.substring(2), 16) :
                            Integer.parseInt(entity.substring(1));
                    replacement = new String(Character.toChars(codePoint));
            }
            m.appendReplacement(s, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(s);
        return s.toString();
    }

    /**
     * The text of a comment, without the indentation its lines share.
     */
    private static String commentText(String text) {
        List<String> lines = commentLines(text);
        return lines.size() == 1 ? lines.get(0).trim() : String.join("\n", lines);
    }

    private static List<String> commentLines(String text) {
        List<String> lines = new ArrayList<>();
        String[] split = text.split("\r?\n", -1);
        // Drop the blank first and last lines of a block comment, and the indentation they share
        int start = 0;
        int end = split.length;
        while (start < end && split[start].trim().isEmpty()) {
            start++;
        }
        while (end > start && split[end - 1].trim().isEmpty()) {
            end--;
        }
        String indent = null;
        for (int i = start; i < end; i++) {
            if (split[i].trim().isEmpty()) {
                continue;
            }
            String leading = split[i].substring(0, split[i].length() - split[i].replaceAll("^\\s+", "").length());
            if (indent == null || leading.length() < indent.length()) {
                indent = leading;
            }
        }
        for (int i = start; i < end; i++) {
            String line = split[i];
            if (indent != null && line.startsWith(indent)) {
                line = line.substring(indent.length());
            }
            lines.add(line.replaceAll("\\s+$", ""));
        }
        return lines;
    }

    /**
     * Prints an element as the file wrote it, without the indentation of its first line.
     */
    static String print(Xml tree) {
        PrintOutputCapture<Integer> out = new PrintOutputCapture<>(0);
        new XmlPrinter<Integer>().visit(tree, out, new Cursor(null, Cursor.ROOT_VALUE));
        String printed = out.getOut().trim();
        String prefix = tree.getPrefix();
        String indent = prefix.substring(prefix.lastIndexOf('\n') + 1);
        if (!indent.isEmpty() && indent.trim().isEmpty()) {
            printed = printed.replace("\n" + indent, "\n");
        }
        return printed;
    }
}
