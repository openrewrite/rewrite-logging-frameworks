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

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;

/**
 * A Log4j 2.x configuration converted from a Log4j 1.x one, written either in the Log4j 2 properties format or in
 * the Log4j 2 XML format.
 */
final class Log4j2Config {

    static final String TODO = "TODO Migrate to Log4j 2: ";

    /**
     * A Log4j 2 plugin element, such as an appender, a layout or a filter.
     */
    static final class Component {
        /**
         * The plugin name, or {@code null} for a Log4j 1 element that has no Log4j 2 counterpart and is kept as a
         * comment only.
         */
        final @Nullable String type;

        /**
         * The identifier of this component under its parent in the properties format.
         */
        String key;

        final Map<String, String> attributes = new LinkedHashMap<>();
        final List<Component> children = new ArrayList<>();
        final List<String> comments = new ArrayList<>();
        final List<Note> notes = new ArrayList<>();

        /**
         * Why this appender is written out commented, or {@code null} when it is active.
         */
        @Nullable
        String disabled;

        Component(@Nullable String type, String key) {
            this.type = type;
            this.key = key;
        }

        Component attribute(String name, @Nullable String value) {
            if (value != null) {
                attributes.put(name, value);
            }
            return this;
        }

        Component withKey(String key) {
            this.key = key;
            return this;
        }

        Component child(Component child) {
            children.add(child);
            return this;
        }
    }

    /**
     * A Log4j 1 setting that has no Log4j 2 equivalent, kept as a comment next to where it was.
     */
    static final class Note {
        final String reason;
        final List<String> original;

        Note(String reason, List<String> original) {
            this.reason = reason;
            this.original = original;
        }
    }

    static final class LoggerConfig {
        /**
         * {@code null} for the root logger.
         */
        final @Nullable String name;
        @Nullable
        String level;
        @Nullable
        String additivity;
        /**
         * The level and appender references in one value that holds a variable, such as
         * {@code ${sys:hadoop.root.logger}}, which Log4j 2.17.2 and later read like Log4j 1.
         */
        @Nullable
        String levelAndRefs;
        final List<String> appenderRefs = new ArrayList<>();
        final List<String> comments = new ArrayList<>();
        final List<Note> notes = new ArrayList<>();

        LoggerConfig(@Nullable String name) {
            this.name = name;
        }
    }

    final List<String> header = new ArrayList<>();
    final List<String> trailer = new ArrayList<>();
    @Nullable
    String status;
    @Nullable
    String monitorInterval;
    final Map<String, String> properties = new LinkedHashMap<>();
    final Map<String, List<String>> propertyComments = new HashMap<>();
    final List<Component> filters = new ArrayList<>();
    final List<Note> notes = new ArrayList<>();
    final List<Component> appenders = new ArrayList<>();
    final LoggerConfig root = new LoggerConfig(null);
    final Map<String, LoggerConfig> loggers = new LinkedHashMap<>();

    /**
     * The level of every reference to an appender, by the appender's name.
     */
    final Map<String, String> appenderRefLevels = new HashMap<>();

    /**
     * Whether Log4j 1 read an empty logger level as {@code DEBUG}, as DOMConfigurator does, rather than leaving the
     * logger to inherit its level, as PropertyConfigurator does.
     */
    boolean emptyLevelIsDebug;

    /**
     * Whether a variable names the appenders of a logger, so which appenders are used is only known at run time.
     */
    boolean dynamicAppenderRefs;

    LoggerConfig logger(String name) {
        return loggers.computeIfAbsent(name, LoggerConfig::new);
    }

    /**
     * Drops the references to appenders that were not converted, so Log4j 2 doesn't report them as missing.
     */
    void removeAppenderRefs(Set<String> appenderNames) {
        removeAppenderRefs(root, appenderNames);
        removeAppenderRefsFromVariables(root, appenderNames);
        for (LoggerConfig logger : loggers.values()) {
            removeAppenderRefs(logger, appenderNames);
            removeAppenderRefsFromVariables(logger, appenderNames);
        }
        for (Component appender : appenders) {
            appender.children.removeIf(c -> "AppenderRef".equals(c.type) && appenderNames.contains(c.attributes.get("ref")));
        }
    }

    /**
     * Drops the references to appenders that were not converted from the file's properties that a logger value names
     * as variables, as in {@code hadoop.root.logger=INFO,console,EventCounter}. A variable at the start of the value
     * holds the level first, one after a comma holds appenders only.
     */
    private void removeAppenderRefsFromVariables(LoggerConfig logger, Set<String> appenderNames) {
        if (logger.levelAndRefs == null) {
            return;
        }
        int comma = logger.levelAndRefs.indexOf(',');
        Matcher m = SYS_VARIABLE.matcher(logger.levelAndRefs);
        while (m.find()) {
            String name = m.group(1);
            String value = properties.get(name);
            if (value == null) {
                continue;
            }
            boolean holdsLevel = comma < 0 || m.start() < comma;
            String[] tokens = value.split(",", -1);
            StringJoiner kept = new StringJoiner(",");
            boolean removed = false;
            for (int i = 0; i < tokens.length; i++) {
                if ((i > 0 || !holdsLevel) && appenderNames.contains(tokens[i].trim())) {
                    removed = true;
                } else {
                    kept.add(tokens[i]);
                }
            }
            if (removed) {
                properties.put(name, kept.toString());
            }
        }
    }

    private static void removeAppenderRefs(LoggerConfig logger, Set<String> appenderNames) {
        logger.appenderRefs.removeAll(appenderNames);
        if (logger.levelAndRefs != null) {
            // The level comes first, then the appenders the value names outside of variables
            String[] tokens = logger.levelAndRefs.split(",", -1);
            StringJoiner kept = new StringJoiner(", ");
            boolean removed = false;
            for (int i = 0; i < tokens.length; i++) {
                if (i > 0 && appenderNames.contains(tokens[i].trim())) {
                    removed = true;
                } else {
                    kept.add(tokens[i].trim());
                }
            }
            if (removed) {
                logger.levelAndRefs = kept.toString();
            }
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // Properties format
    // ------------------------------------------------------------------------------------------------------------

    /**
     * The properties format allows one filter per appender, without the {@code Filters} composite of the XML format.
     * An appender threshold moves to the level of the references to the appender, and further filters are left out.
     */
    void fitPropertiesFormat() {
        for (Component appender : appenders) {
            for (int i = 0; i < appender.children.size(); i++) {
                Component composite = appender.children.get(i);
                if (!"Filters".equals(composite.type)) {
                    continue;
                }
                List<Component> filters = new ArrayList<>(composite.children);
                Component first = filters.get(0);
                // A logger value with variables names its appenders at run time, so no reference can take the level
                if ("ThresholdFilter".equals(first.type) && !dynamicAppenderRefs) {
                    String level = first.attributes.get("level");
                    appenderRefLevels.put(appender.key, level);
                    for (Component other : appenders) {
                        for (Component ref : other.children) {
                            if ("AppenderRef".equals(ref.type) && appender.key.equals(ref.attributes.get("ref"))) {
                                ref.attributes.put("level", level);
                            }
                        }
                    }
                    filters.remove(0);
                }
                Component kept = filters.get(0);
                appender.children.set(i, kept.withKey("filter." + kept.key));
                for (Component dropped : filters.subList(1, filters.size())) {
                    String reason = "The Log4j 2 properties format allows one filter per appender, so the " + dropped.type +
                                    " is left out; move the configuration to XML to keep it";
                    PropertiesWriter w = new PropertiesWriter(emptyMap());
                    w.component("appender." + propertiesId(appender.key) + ".filter." + dropped.key, dropped);
                    appender.notes.add(new Note(reason, Arrays.asList(w.toString().split("\n"))));
                }
            }
        }
    }

    private static final Pattern SYS_VARIABLE = Pattern.compile("\\$\\{sys:([^{}:]+)}");

    /**
     * Log4j 1 reads a variable that is neither a system property nor one of the file's properties as empty. Log4j 2
     * keeps such a variable as text and rejects an empty level, so each variable the file doesn't define gets the
     * default Log4j 1 would have used:
     * <ul>
     *     <li>in a logger level, {@code DEBUG} in an XML file; in a properties file, {@code DEBUG} for the root and the
     *     inherited level for any other logger, which PropertyConfigurator leaves as it is;</li>
     *     <li>in an appender threshold or a level range bound, {@code DEBUG};</li>
     *     <li>in the threshold of the whole configuration, {@code ALL}, and in a level match filter, a level no event
     *     has, as Log4j 1 leaves both out;</li>
     *     <li>in a number, such as a file size or a port, Log4j 1's default of the option;</li>
     *     <li>anywhere else, the empty text.</li>
     * </ul>
     */
    private void defaultVariables() {
        defaultLevel(root, "DEBUG");
        List<LoggerConfig> byDepth = new ArrayList<>(loggers.values());
        byDepth.sort(Comparator.comparingInt(l -> Objects.requireNonNull(l.name).length()));
        for (LoggerConfig logger : byDepth) {
            defaultLevel(logger, emptyLevelIsDebug ? "DEBUG" : inheritedLevel(Objects.requireNonNull(logger.name)));
        }
        for (Component filter : filters) {
            defaultComponentValues(filter, "ALL");
        }
        for (Component appender : appenders) {
            defaultComponentValues(appender, "DEBUG");
        }
        appenderRefLevels.replaceAll((appender, level) -> defaults(level, "DEBUG"));
    }

    /**
     * Log4j 1 lets appenders of any kind write the same file, while Log4j 2 shares one manager per file name and fails
     * to create an appender of another kind than the first.
     */
    private void noteSharedFiles() {
        Map<String, String> typeByFile = new HashMap<>();
        for (Component appender : appenders) {
            String fileName = appender.attributes.get("fileName");
            if (appender.type == null || appender.disabled != null || fileName == null) {
                continue;
            }
            String first = typeByFile.putIfAbsent(fileName, appender.type);
            if (first != null && !first.equals(appender.type)) {
                appender.notes.add(new Note("Log4j 2 can't write " + fileName + " from both a " + first + " and a " +
                                            appender.type + " appender, so it fails to create " + appender.attributes.get("name") +
                                            "; give it a file of its own", emptyList()));
            }
        }
    }

    /**
     * Log4j 1's default of each number option, which it keeps when a variable leaves the option empty, by the Log4j 2
     * component and attribute the option becomes. Log4j 2 fails to create the appender of an empty number.
     */
    private static final Map<String, Map<String, String>> NUMBER_DEFAULTS = new HashMap<>();

    static {
        NUMBER_DEFAULTS.put("SizeBasedTriggeringPolicy", singletonMap("size", "10 MB"));
        NUMBER_DEFAULTS.put("DefaultRolloverStrategy", singletonMap("max", "1"));
        NUMBER_DEFAULTS.put("Syslog", singletonMap("port", "514"));
        NUMBER_DEFAULTS.put("Async", singletonMap("bufferSize", "128"));
        NUMBER_DEFAULTS.put("File", singletonMap("bufferSize", "8192"));
        NUMBER_DEFAULTS.put("RollingFile", singletonMap("bufferSize", "8192"));
    }

    private void defaultComponentValues(Component c, String threshold) {
        if ("ThresholdFilter".equals(c.type) || "AppenderRef".equals(c.type)) {
            c.attributes.computeIfPresent("level", (k, level) -> defaults(level, threshold));
        } else if ("LevelRangeFilter".equals(c.type)) {
            c.attributes.computeIfPresent("minLevel", (k, level) -> defaults(level, "DEBUG"));
            c.attributes.computeIfPresent("maxLevel", (k, level) -> defaults(level, "DEBUG"));
        } else if ("LevelMatchFilter".equals(c.type)) {
            // No event is logged at OFF, so the filter matches none
            c.attributes.computeIfPresent("level", (k, level) -> defaults(level, "OFF"));
        }
        for (Map.Entry<String, String> number : NUMBER_DEFAULTS.getOrDefault(c.type, emptyMap()).entrySet()) {
            c.attributes.computeIfPresent(number.getKey(), (k, value) -> defaults(value, number.getValue()));
        }
        for (Component child : c.children) {
            defaultComponentValues(child, threshold);
        }
    }

    private void defaultLevel(LoggerConfig logger, String inherited) {
        if (logger.level != null) {
            logger.level = defaults(logger.level, inherited);
        }
        if (logger.levelAndRefs != null) {
            int comma = logger.levelAndRefs.indexOf(',');
            logger.levelAndRefs = comma < 0 ? defaults(logger.levelAndRefs, inherited) :
                    defaults(logger.levelAndRefs.substring(0, comma), inherited) + logger.levelAndRefs.substring(comma);
        }
    }

    private String inheritedLevel(String name) {
        for (int dot = name.lastIndexOf('.'); dot > 0; dot = name.lastIndexOf('.', dot - 1)) {
            String level = levelOf(loggers.get(name.substring(0, dot)));
            if (level != null) {
                return level;
            }
        }
        String level = levelOf(root);
        return level == null ? "DEBUG" : level;
    }

    private static @Nullable String levelOf(@Nullable LoggerConfig logger) {
        if (logger == null) {
            return null;
        }
        if (logger.levelAndRefs != null) {
            int comma = logger.levelAndRefs.indexOf(',');
            String level = (comma < 0 ? logger.levelAndRefs : logger.levelAndRefs.substring(0, comma)).trim();
            return level.isEmpty() ? null : level;
        }
        return logger.level;
    }

    /**
     * System properties every JVM sets.
     */
    private static final Set<String> JVM_PROPERTIES = new HashSet<>(Arrays.asList(
            "java.io.tmpdir", "java.home", "java.version", "java.vendor", "java.class.path", "user.home", "user.dir",
            "user.name", "os.name", "os.arch", "os.version", "file.separator", "path.separator", "line.separator"));

    private String defaults(String value, String defaultValue) {
        Matcher m = SYS_VARIABLE.matcher(value);
        StringBuffer s = new StringBuffer();
        while (m.find()) {
            String name = m.group(1);
            String replacement = properties.containsKey(name) || JVM_PROPERTIES.contains(name) ? m.group() :
                    // A logger whose level is the variable its parent's level is already has the parent's default
                    defaultValue.startsWith("${sys:" + name + ":-") ? defaultValue :
                    "${sys:" + name + ":-" + defaultValue + "}";
            m.appendReplacement(s, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(s);
        return s.toString();
    }

    String toProperties() {
        defaultVariables();
        noteSharedFiles();
        return defaults(propertiesText(), "");
    }

    private String propertiesText() {
        PropertiesWriter w = new PropertiesWriter(appenderRefLevels);
        for (String line : header) {
            w.comment(line);
        }
        if (!header.isEmpty()) {
            w.blank();
        }
        boolean global = false;
        if (status != null) {
            w.entry("status", status);
            global = true;
        }
        if (monitorInterval != null) {
            w.entry("monitorInterval", monitorInterval);
            global = true;
        }
        for (Map.Entry<String, String> property : properties.entrySet()) {
            for (String comment : propertyComments.getOrDefault(property.getKey(), emptyList())) {
                w.comment(comment);
            }
            w.entry("property." + property.getKey(), property.getValue());
            global = true;
        }
        for (Component filter : filters) {
            w.component("filter." + filter.key, filter);
            global = true;
        }
        if (!notes.isEmpty()) {
            if (global) {
                w.blank();
            }
            w.notes(notes);
            global = true;
        }

        for (Component appender : appenders) {
            if (global) {
                w.blank();
            }
            global = true;
            for (String comment : appender.comments) {
                w.comment(comment);
            }
            w.notes(appender.notes);
            if (appender.type != null && appender.disabled != null) {
                w.comment(appender.disabled);
                PropertiesWriter disabled = new PropertiesWriter(appenderRefLevels);
                disabled.component("appender." + propertiesId(appender.key), appender);
                for (String line : disabled.toString().split("\n")) {
                    w.comment(line);
                }
            } else if (appender.type != null) {
                w.component("appender." + propertiesId(appender.key), appender);
            }
        }

        if (global) {
            w.blank();
        }
        w.logger("rootLogger", root);
        Set<String> ids = new HashSet<>();
        for (LoggerConfig logger : loggers.values()) {
            w.blank();
            w.logger("logger." + loggerId(Objects.requireNonNull(logger.name), ids), logger);
        }
        if (!trailer.isEmpty()) {
            w.blank();
            for (String line : trailer) {
                w.comment(line);
            }
        }
        return w.toString();
    }

    /**
     * The identifier of an appender in the keys of the properties format, which splits keys at dots, where Log4j 1
     * allows any name, such as {@code system.out}.
     */
    private static String propertiesId(String name) {
        return name.replaceAll("[^A-Za-z0-9_-]", "_");
    }

    private static String loggerId(String name, Set<String> ids) {
        String id = name.replaceAll("[^A-Za-z0-9_-]", "_");
        if (id.isEmpty()) {
            id = "logger";
        }
        String unique = id;
        for (int i = 2; !ids.add(unique); i++) {
            unique = id + "_" + i;
        }
        return unique;
    }

    private static final class PropertiesWriter {
        private final StringBuilder out = new StringBuilder();
        private final Map<String, String> levels;

        PropertiesWriter(Map<String, String> levels) {
            this.levels = levels;
        }

        void blank() {
            if (out.length() > 0 && !out.toString().endsWith("\n\n")) {
                out.append('\n');
            }
        }

        void comment(String text) {
            out.append(text.isEmpty() ? "#" : "# " + text).append('\n');
        }

        void notes(List<Note> notes) {
            for (Note note : notes) {
                comment(TODO + note.reason);
                for (String original : note.original) {
                    for (String line : original.split("\r?\n")) {
                        comment(line);
                    }
                }
            }
        }

        void entry(String key, String value) {
            out.append(key).append(" = ").append(escapeValue(value)).append('\n');
        }

        void component(String prefix, Component component) {
            entry(prefix + ".type", Objects.requireNonNull(component.type));
            for (Map.Entry<String, String> attribute : component.attributes.entrySet()) {
                entry(prefix + "." + attribute.getKey(), attribute.getValue());
            }
            for (Component child : component.children) {
                component(prefix + "." + child.key, child);
            }
        }

        void logger(String prefix, LoggerConfig logger) {
            for (String comment : logger.comments) {
                comment(comment);
            }
            notes(logger.notes);
            // The short form "level, appenders" holds the level and the references when the value has variables
            if (logger.levelAndRefs != null) {
                entry(prefix, logger.levelAndRefs);
            }
            if (logger.name != null) {
                entry(prefix + ".name", logger.name);
            }
            if (logger.levelAndRefs == null && logger.level != null) {
                entry(prefix + ".level", logger.level);
            }
            if (logger.additivity != null) {
                entry(prefix + ".additivity", logger.additivity);
            }
            if (logger.levelAndRefs == null) {
                for (String ref : logger.appenderRefs) {
                    entry(prefix + ".appenderRef." + propertiesId(ref) + ".ref", ref);
                    if (levels.containsKey(ref)) {
                        entry(prefix + ".appenderRef." + propertiesId(ref) + ".level", levels.get(ref));
                    }
                }
            }
        }

        /**
         * Escapes a value the way {@link java.util.Properties#store} does, keeping it on one line.
         */
        private static String escapeValue(String value) {
            StringBuilder s = new StringBuilder(value.length());
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '\\':
                        s.append("\\\\");
                        break;
                    case '\n':
                        s.append("\\n");
                        break;
                    case '\r':
                        s.append("\\r");
                        break;
                    case '\t':
                        s.append("\\t");
                        break;
                    case '\f':
                        s.append("\\f");
                        break;
                    case ' ':
                        s.append(i == 0 ? "\\ " : " ");
                        break;
                    default:
                        if (c < 0x20 || c > 0x7e) {
                            // Log4j 2 loads a properties file as ISO-8859-1, as Properties#load(InputStream) does
                            s.append(String.format("\\u%04X", (int) c));
                        } else {
                            s.append(c);
                        }
                }
            }
            return s.toString();
        }

        @Override
        public String toString() {
            return out.toString();
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // XML format
    // ------------------------------------------------------------------------------------------------------------

    String toXml(String prolog, String indent) {
        defaultVariables();
        noteSharedFiles();
        return defaults(xmlText(prolog, indent), "");
    }

    private String xmlText(String prolog, String indent) {
        XmlWriter w = new XmlWriter(indent);
        w.raw(prolog);
        for (String line : header) {
            w.comment(0, line);
        }
        StringBuilder configuration = new StringBuilder("<Configuration");
        if (status != null) {
            configuration.append(" status=\"").append(escapeXml(status)).append('"');
        }
        if (monitorInterval != null) {
            configuration.append(" monitorInterval=\"").append(escapeXml(monitorInterval)).append('"');
        }
        w.line(0, configuration.append('>').toString());
        if (!properties.isEmpty()) {
            w.line(1, "<Properties>");
            for (Map.Entry<String, String> property : properties.entrySet()) {
                for (String comment : propertyComments.getOrDefault(property.getKey(), emptyList())) {
                    w.comment(2, comment);
                }
                w.line(2, "<Property name=\"" + escapeXml(property.getKey()) + "\">" +
                          escapeXml(property.getValue()) + "</Property>");
            }
            w.line(1, "</Properties>");
        }
        w.notes(1, notes);
        for (Component filter : filters) {
            w.component(1, filter);
        }
        if (!appenders.isEmpty()) {
            w.line(1, "<Appenders>");
            for (Component appender : appenders) {
                for (String comment : appender.comments) {
                    w.comment(2, comment);
                }
                w.notes(2, appender.notes);
                if (appender.type != null && appender.disabled != null) {
                    XmlWriter disabled = new XmlWriter(w.indent);
                    disabled.component(0, appender);
                    w.line(2, "<!-- " + sanitizeComment(appender.disabled));
                    for (String line : disabled.toString().split("\n")) {
                        w.line(2, sanitizeComment(line));
                    }
                    w.line(2, "-->");
                } else if (appender.type != null) {
                    w.component(2, appender);
                }
            }
            w.line(1, "</Appenders>");
        }
        w.line(1, "<Loggers>");
        for (LoggerConfig logger : loggers.values()) {
            w.logger(2, logger);
        }
        w.logger(2, root);
        w.line(1, "</Loggers>");
        w.line(0, "</Configuration>");
        for (String line : trailer) {
            w.comment(0, line);
        }
        return w.toString();
    }

    static String escapeXml(String value) {
        StringBuilder s = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&':
                    s.append("&amp;");
                    break;
                case '<':
                    s.append("&lt;");
                    break;
                case '>':
                    s.append("&gt;");
                    break;
                case '"':
                    s.append("&quot;");
                    break;
                case '\n':
                    s.append("&#10;");
                    break;
                case '\r':
                    s.append("&#13;");
                    break;
                case '\t':
                    s.append("&#9;");
                    break;
                default:
                    s.append(c);
            }
        }
        return s.toString();
    }

    /**
     * Keeps text valid inside an XML comment, which may not contain {@code --} nor end with {@code -}.
     */
    static String sanitizeComment(String text) {
        String s = text;
        while (s.contains("--")) {
            s = s.replace("--", "- -");
        }
        return s.endsWith("-") ? s + " " : s;
    }

    /**
     * The text of a one-line XML comment.
     */
    static String xmlComment(String text) {
        return text.isEmpty() ? "" : " " + sanitizeComment(text) + " ";
    }

    private static final class XmlWriter {
        private final StringBuilder out = new StringBuilder();
        private final String indent;

        XmlWriter(String indent) {
            this.indent = indent;
        }

        void raw(String text) {
            out.append(text);
        }

        void line(int depth, String text) {
            for (int i = 0; i < depth && !text.isEmpty(); i++) {
                out.append(indent);
            }
            out.append(text).append('\n');
        }

        /**
         * Writes a comment, keeping a comment of several lines in one block.
         */
        void comment(int depth, String text) {
            if (!text.contains("\n")) {
                line(depth, "<!--" + xmlComment(text) + "-->");
                return;
            }
            line(depth, "<!--");
            for (String l : text.split("\n", -1)) {
                line(depth, sanitizeComment(l));
            }
            line(depth, "-->");
        }

        void notes(int depth, List<Note> notes) {
            for (Note note : notes) {
                if (note.original.isEmpty()) {
                    line(depth, "<!-- " + sanitizeComment(TODO + note.reason) + " -->");
                    continue;
                }
                line(depth, "<!-- " + sanitizeComment(TODO + note.reason));
                for (String original : note.original) {
                    for (String l : original.trim().split("\r?\n")) {
                        line(depth, sanitizeComment(l).replaceAll("\\s+$", ""));
                    }
                }
                line(depth, "-->");
            }
        }

        void component(int depth, Component component) {
            StringBuilder start = new StringBuilder("<").append(component.type);
            for (Map.Entry<String, String> attribute : component.attributes.entrySet()) {
                start.append(' ').append(attribute.getKey()).append("=\"").append(escapeXml(attribute.getValue())).append('"');
            }
            if (component.children.isEmpty()) {
                line(depth, start.append("/>").toString());
                return;
            }
            line(depth, start.append('>').toString());
            for (Component child : component.children) {
                for (String comment : child.comments) {
                    comment(depth + 1, comment);
                }
                notes(depth + 1, child.notes);
                if (child.type != null) {
                    component(depth + 1, child);
                }
            }
            line(depth, "</" + component.type + ">");
        }

        void logger(int depth, LoggerConfig logger) {
            for (String comment : logger.comments) {
                comment(depth, comment);
            }
            notes(depth, logger.notes);
            String tag = logger.name == null ? "Root" : "Logger";
            StringBuilder start = new StringBuilder("<").append(tag);
            if (logger.name != null) {
                start.append(" name=\"").append(escapeXml(logger.name)).append('"');
            }
            if (logger.level != null) {
                start.append(" level=\"").append(escapeXml(logger.level)).append('"');
            }
            if (logger.additivity != null) {
                start.append(" additivity=\"").append(escapeXml(logger.additivity)).append('"');
            }
            if (logger.appenderRefs.isEmpty()) {
                line(depth, start.append("/>").toString());
                return;
            }
            line(depth, start.append('>').toString());
            for (String ref : logger.appenderRefs) {
                line(depth + 1, "<AppenderRef ref=\"" + escapeXml(ref) + "\"/>");
            }
            line(depth, "</" + tag + ">");
        }

        @Override
        public String toString() {
            return out.toString();
        }
    }
}
