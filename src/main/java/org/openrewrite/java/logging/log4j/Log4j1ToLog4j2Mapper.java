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
import org.openrewrite.java.logging.log4j.Log4j2Config.Component;
import org.openrewrite.java.logging.log4j.Log4j2Config.Note;

import java.util.*;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Collections.singletonList;

/**
 * Maps Log4j 1.x appenders, layouts, filters and levels to their Log4j 2.x Core counterparts. The mapping follows the
 * {@code org.apache.log4j.builders} package and {@code Log4j1ConfigurationParser} of Log4j's {@code log4j-1.2-api},
 * and Log4j's "Migrating from Log4j 1" guide. Unlike the bridge, it only uses plugins of {@code log4j-core}, so the
 * {@code %p}, {@code %x} and {@code %X} converters are kept rather than replaced by the bridge's {@code %v1Level},
 * {@code %ndc} and {@code %properties}.
 */
final class Log4j1ToLog4j2Mapper {

    private static final Set<String> LEVELS = new HashSet<>(Arrays.asList(
            "ALL", "TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL", "OFF"));

    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^}:$]+)}");

    /**
     * Receives the setting and the reason for everything that is not converted.
     */
    private final BiConsumer<String, String> issues;

    Log4j1ToLog4j2Mapper(BiConsumer<String, String> issues) {
        this.issues = issues;
    }

    /**
     * Log4j 1 resolves {@code ${name}} from the system properties first and then from the configuration file's own
     * properties. Log4j 2 resolves {@code ${sys:name}} the same way: when the system property is missing, it falls back
     * to the configuration's properties.
     */
    static String variables(String value) {
        Matcher m = VARIABLE.matcher(value);
        StringBuffer s = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(s, Matcher.quoteReplacement("${sys:" + m.group(1) + "}"));
        }
        m.appendTail(s);
        return s.toString();
    }

    /**
     * The Log4j 2 level for a Log4j 1 level, or {@code null} where the logger inherits its level.
     *
     * @param setting where the level is configured, for the data table
     */
    @Nullable
    String level(String value, String setting) {
        String level = value.trim();
        if (level.isEmpty() || "INHERITED".equalsIgnoreCase(level) || "NULL".equalsIgnoreCase(level)) {
            return null;
        }
        if (level.contains("${")) {
            return variables(level);
        }
        if (level.contains("#")) {
            issues.accept(setting, "The custom level " + level + " has no Log4j 2 equivalent; DEBUG is used in its place");
            return "DEBUG";
        }
        String upper = level.toUpperCase(Locale.ROOT);
        if (!LEVELS.contains(upper)) {
            // Log4j 1 falls back to DEBUG for an unknown level
            issues.accept(setting, "Log4j 1 read the unknown level " + level + " as DEBUG");
            return "DEBUG";
        }
        return upper;
    }

    Component appender(Log4j1Element appender) {
        String name = Objects.requireNonNull(appender.name);
        String className = appender.className == null ? "" : appender.className.trim();
        Component c;
        switch (className) {
            case "org.apache.log4j.ConsoleAppender":
                c = new Component("Console", name).attribute("name", name);
                String target = appender.get("Target");
                if ("System.err".equals(target)) {
                    c.attribute("target", "SYSTEM_ERR");
                } else if (target != null && !"System.out".equals(target)) {
                    unsupported(appender, c, "Target", "Log4j 1 writes to System.out for the unknown target " + target);
                }
                c.attribute("follow", variablesOrNull(appender.get("Follow")));
                c.attribute("immediateFlush", variablesOrNull(appender.get("ImmediateFlush")));
                break;
            case "org.apache.log4j.FileAppender":
                c = new Component("File", name).attribute("name", name);
                fileAttributes(appender, c);
                break;
            case "org.apache.log4j.RollingFileAppender": {
                c = new Component("RollingFile", name).attribute("name", name);
                String fileName = fileAttributes(appender, c);
                c.attributes.put("filePattern", fileName + ".%i");
                // A size in bytes, which Log4j 1 also takes as MaximumFileSize
                String maxFileSize = appender.get("MaxFileSize");
                String maximumFileSize = appender.get("MaximumFileSize");
                String size = maxFileSize != null ? maxFileSize : maximumFileSize != null ? maximumFileSize : "10 MB";
                c.child(new Component("Policies", "policies")
                        .child(new Component("SizeBasedTriggeringPolicy", "size").attribute("size", variables(size))));
                String maxBackupIndex = appender.get("MaxBackupIndex", "1");
                if ("0".equals(maxBackupIndex)) {
                    issues.accept(setting(appender, "MaxBackupIndex"),
                            "Log4j 1 truncates the file without a backup, while Log4j 2 keeps at least one backup");
                    maxBackupIndex = "1";
                }
                c.child(new Component("DefaultRolloverStrategy", "strategy")
                        .attribute("max", variables(maxBackupIndex))
                        .attribute("fileIndex", "min"));
                break;
            }
            case "org.apache.log4j.DailyRollingFileAppender": {
                c = new Component("RollingFile", name).attribute("name", name);
                String fileName = fileAttributes(appender, c);
                String datePattern = appender.get("DatePattern", "'.'yyyy-MM-dd");
                c.attributes.put("filePattern", fileName + filePatternDate(variables(datePattern)));
                c.child(new Component("Policies", "policies")
                        .child(new Component("TimeBasedTriggeringPolicy", "time").attribute("modulate", "true")));
                break;
            }
            case "org.apache.log4j.varia.NullAppender":
                c = new Component("Null", name).attribute("name", name);
                break;
            case "org.apache.log4j.AsyncAppender":
                c = new Component("Async", name).attribute("name", name);
                c.attribute("bufferSize", variablesOrNull(appender.get("BufferSize")));
                c.attribute("blocking", variablesOrNull(appender.get("Blocking")));
                c.attribute("includeLocation", variablesOrNull(appender.get("LocationInfo")));
                for (int i = 0; i < appender.appenderRefs.size(); i++) {
                    String ref = appender.appenderRefs.get(i);
                    c.child(new Component("AppenderRef", "appenderRef" + (i + 1)).attribute("ref", ref));
                }
                break;
            case "org.apache.log4j.net.SyslogAppender": {
                c = new Component("Syslog", name).attribute("name", name);
                String host = appender.get("SyslogHost");
                if (host != null) {
                    host = variables(host);
                    int colon = host.lastIndexOf(':');
                    if (colon > 0 && host.indexOf(':') == colon && !host.contains("${")) {
                        c.attribute("host", host.substring(0, colon));
                        c.attribute("port", host.substring(colon + 1));
                    } else {
                        c.attribute("host", host).attribute("port", "514");
                    }
                } else {
                    c.attribute("port", "514");
                }
                c.attribute("protocol", "UDP");
                String facility = appender.get("Facility");
                if (facility != null) {
                    c.attribute("facility", variables(facility).toUpperCase(Locale.ROOT));
                }
                if (appender.layout != null) {
                    issues.accept("appender " + name + " layout",
                            "Log4j 2's Syslog appender formats messages with its own syslog layout, so the Log4j 1 layout is left out");
                    c.notes.add(new Note("Log4j 2's Syslog appender formats messages with its own syslog layout, so this Log4j 1 layout is left out",
                            singletonList(appender.layout.original)));
                    appender.layout = null;
                }
                break;
            }
            default: {
                String reason = className.isEmpty() ?
                        "The appender " + name + " declares no class" :
                        className.startsWith("org.apache.log4j.") ?
                                "The Log4j 1 appender " + className + " is not converted; configure its Log4j 2 counterpart by hand" :
                                "The appender class " + className + " is not a Log4j 2 plugin; port it to Log4j 2 by hand";
                issues.accept("appender " + name, reason);
                Component unsupported = new Component(null, name);
                unsupported.comments.addAll(appender.comments);
                unsupported.notes.add(new Note(reason, appender.originalLines));
                return unsupported;
            }
        }
        c.comments.addAll(appender.comments);

        Component layout = appender.layout == null ? null : layout(appender, appender.layout);
        String encoding = appender.get("Encoding");
        if (encoding != null) {
            if (layout != null && ("PatternLayout".equals(layout.type) || "HtmlLayout".equals(layout.type))) {
                layout.attribute("charset", variables(encoding));
            } else {
                unsupported(appender, c, "Encoding", "Log4j 2 sets the encoding on the layout, which this appender has none of");
            }
        }
        if (layout != null) {
            c.child(layout);
        }

        List<Component> filters = new ArrayList<>();
        String threshold = appender.get("Threshold");
        if (threshold != null) {
            String level = level(threshold, setting(appender, "Threshold"));
            if (level != null) {
                filters.add(new Component("ThresholdFilter", "threshold").attribute("level", level));
            }
        }
        for (Log4j1Element filter : appender.filters) {
            Component f = filter(appender, filter);
            if (f != null) {
                filters.add(f);
            }
        }
        // A DenyAllFilter after a filter turns the NEUTRAL outcomes of that filter into DENY
        while (filters.size() > 1 && "DenyAllFilter".equals(filters.get(filters.size() - 1).type) &&
               !"ThresholdFilter".equals(filters.get(filters.size() - 2).type)) {
            filters.remove(filters.size() - 1);
            Component last = filters.get(filters.size() - 1);
            last.attributes.put("onMatch", denyIfNeutral(last.attributes.get("onMatch")));
            last.attributes.put("onMismatch", denyIfNeutral(last.attributes.get("onMismatch")));
        }
        if (filters.size() == 1) {
            c.child(filters.get(0).withKey("filter." + filters.get(0).key));
        } else if (filters.size() > 1) {
            Component composite = new Component("Filters", "filter.filters");
            filters.forEach(composite::child);
            c.child(composite);
        }

        c.notes.addAll(pendingNotes);
        pendingNotes.clear();
        for (Map.Entry<String, List<String>> child : appender.unsupportedChildren.entrySet()) {
            String reason = "Log4j 2 has no counterpart of the " + child.getKey() + " of " + className;
            issues.accept("appender " + name + " " + child.getKey(), reason);
            c.notes.add(new Note(reason, child.getValue()));
        }
        for (Log4j1Element.Param param : appender.unusedParams()) {
            unsupported(c, setting(appender, param.name), param.original,
                    "Log4j 2's " + c.type + " appender has no counterpart of the " + param.name + " option");
        }
        return c;
    }

    /**
     * The options that {@code FileAppender} and its subclasses share. Returns the file name.
     */
    private String fileAttributes(Log4j1Element appender, Component c) {
        String file = appender.get("File");
        if (file == null) {
            issues.accept(setting(appender, "File"), "Log4j 1 doesn't open this appender, which names no File");
            file = "";
        }
        String fileName = variables(file);
        c.attributes.put("fileName", fileName);
        c.attribute("append", variablesOrNull(appender.get("Append")));
        String bufferedIo = appender.get("BufferedIO");
        String immediateFlush = appender.get("ImmediateFlush");
        if ("true".equalsIgnoreCase(bufferedIo)) {
            c.attributes.put("bufferedIo", "true");
            // Log4j 1's FileAppender turns off immediate flush when it buffers
            immediateFlush = "false";
        } else if (bufferedIo != null) {
            c.attributes.put("bufferedIo", variables(bufferedIo));
        }
        c.attribute("bufferSize", variablesOrNull(appender.get("BufferSize")));
        c.attribute("immediateFlush", variablesOrNull(immediateFlush));
        return fileName;
    }

    /**
     * Turns a {@code DailyRollingFileAppender} date pattern, such as {@code '.'yyyy-MM-dd}, into the date part of a
     * Log4j 2 file pattern, such as {@code .%d{yyyy-MM-dd}}. Quoted text and punctuation before the first and after
     * the last date field move outside the {@code %d} converter.
     */
    static String filePatternDate(String datePattern) {
        // Split into literal text and runs of SimpleDateFormat letters
        List<String[]> tokens = new ArrayList<>(); // {kind, source, literal}
        int i = 0;
        while (i < datePattern.length()) {
            char c = datePattern.charAt(i);
            if (c == '\'') {
                int end = datePattern.indexOf('\'', i + 1);
                if (end < 0) {
                    end = datePattern.length() - 1;
                }
                String literal = end == i + 1 ? "'" : datePattern.substring(i + 1, end);
                tokens.add(new String[]{"literal", datePattern.substring(i, end + 1), literal});
                i = end + 1;
            } else if (Character.isLetter(c)) {
                int start = i;
                while (i < datePattern.length() && datePattern.charAt(i) == c) {
                    i++;
                }
                tokens.add(new String[]{"date", datePattern.substring(start, i), ""});
            } else {
                tokens.add(new String[]{"literal", String.valueOf(c), String.valueOf(c)});
                i++;
            }
        }
        int first = -1;
        int last = -1;
        for (int t = 0; t < tokens.size(); t++) {
            if ("date".equals(tokens.get(t)[0])) {
                if (first < 0) {
                    first = t;
                }
                last = t;
            }
        }
        if (first < 0) {
            return "%d{" + datePattern + "}";
        }
        StringBuilder s = new StringBuilder();
        for (int t = 0; t < first; t++) {
            s.append(tokens.get(t)[2].replace("%", "%%"));
        }
        s.append("%d{");
        for (int t = first; t <= last; t++) {
            s.append(tokens.get(t)[1]);
        }
        s.append('}');
        for (int t = last + 1; t < tokens.size(); t++) {
            s.append(tokens.get(t)[2].replace("%", "%%"));
        }
        return s.toString();
    }

    private @Nullable Component layout(Log4j1Element appender, Log4j1Element layout) {
        String className = layout.className == null ? "" : layout.className.trim();
        Component c;
        switch (className) {
            case "org.apache.log4j.PatternLayout":
            case "org.apache.log4j.EnhancedPatternLayout":
                c = new Component("PatternLayout", "layout")
                        .attribute("pattern", variables(layout.get("ConversionPattern", "%m%n")));
                break;
            case "org.apache.log4j.SimpleLayout":
                c = new Component("PatternLayout", "layout").attribute("pattern", "%p - %m%n");
                break;
            case "org.apache.log4j.TTCCLayout": {
                StringBuilder pattern = new StringBuilder();
                String dateFormat = layout.get("DateFormat", "RELATIVE");
                String timeZone = layout.get("TimeZone");
                if ("RELATIVE".equalsIgnoreCase(dateFormat)) {
                    pattern.append("%r ");
                } else if (!"NULL".equalsIgnoreCase(dateFormat)) {
                    pattern.append("%d{").append(dateFormat).append('}');
                    if (timeZone != null) {
                        pattern.append('{').append(timeZone).append('}');
                    }
                    pattern.append(' ');
                }
                if (Boolean.parseBoolean(layout.get("ThreadPrinting", "true"))) {
                    pattern.append("[%t] ");
                }
                pattern.append("%p ");
                if (Boolean.parseBoolean(layout.get("CategoryPrefixing", "true"))) {
                    pattern.append("%c ");
                }
                if (Boolean.parseBoolean(layout.get("ContextPrinting", "true"))) {
                    pattern.append("%notEmpty{%x }");
                }
                pattern.append("- %m%n");
                c = new Component("PatternLayout", "layout").attribute("pattern", variables(pattern.toString()));
                break;
            }
            case "org.apache.log4j.HTMLLayout":
                c = new Component("HtmlLayout", "layout")
                        .attribute("title", variablesOrNull(layout.get("Title")))
                        .attribute("locationInfo", variablesOrNull(layout.get("LocationInfo")));
                break;
            default: {
                String reason = "org.apache.log4j.xml.XMLLayout".equals(className) ?
                        "Log4j 2 Core has no equivalent of Log4j 1's XMLLayout; the appender uses Log4j 2's default layout until one is chosen" :
                        "The layout " + className + " is not converted; the appender uses Log4j 2's default layout until one is chosen";
                issues.accept("appender " + appender.name + " layout", reason);
                // Placed on the appender, since the layout is left out
                pendingNotes.add(new Note(reason, originals(layout)));
                return null;
            }
        }
        for (Log4j1Element.Param param : layout.unusedParams()) {
            unsupported(c, "appender " + appender.name + " layout." + param.name, param.original,
                    "Log4j 2's " + c.type + " has no counterpart of the " + param.name + " option");
        }
        return c;
    }

    /**
     * Notes for the layout or filters that were left out of the appender being mapped.
     */
    private final List<Note> pendingNotes = new ArrayList<>();

    private @Nullable Component filter(Log4j1Element appender, Log4j1Element filter) {
        String className = filter.className == null ? "" : filter.className.trim();
        String key = filter.name == null ? "filter" : filter.name.replaceAll("[^A-Za-z0-9_-]", "_");
        Component c;
        switch (className) {
            case "org.apache.log4j.varia.LevelRangeFilter": {
                // Log4j 2 orders levels the other way round, so LevelMax becomes minLevel (LOG4J2-2315)
                String levelMin = filter.get("LevelMin");
                String levelMax = filter.get("LevelMax");
                boolean acceptOnMatch = Boolean.parseBoolean(filter.get("AcceptOnMatch", "false"));
                c = new Component("LevelRangeFilter", key)
                        .attribute("minLevel", levelMax == null ? null : level(levelMax, "appender " + appender.name + " filter"))
                        .attribute("maxLevel", levelMin == null ? null : level(levelMin, "appender " + appender.name + " filter"))
                        .attribute("onMatch", acceptOnMatch ? "ACCEPT" : "NEUTRAL")
                        .attribute("onMismatch", "DENY");
                break;
            }
            case "org.apache.log4j.varia.LevelMatchFilter": {
                String level = filter.get("LevelToMatch");
                boolean acceptOnMatch = Boolean.parseBoolean(filter.get("AcceptOnMatch", "true"));
                c = new Component("LevelMatchFilter", key)
                        .attribute("level", level == null ? "ERROR" : level(level, "appender " + appender.name + " filter"))
                        .attribute("onMatch", acceptOnMatch ? "ACCEPT" : "DENY")
                        .attribute("onMismatch", "NEUTRAL");
                break;
            }
            case "org.apache.log4j.varia.StringMatchFilter": {
                String text = filter.get("StringToMatch");
                if (text == null) {
                    // Log4j 1 lets every event through such a filter
                    return null;
                }
                boolean acceptOnMatch = Boolean.parseBoolean(filter.get("AcceptOnMatch", "true"));
                c = new Component("StringMatchFilter", key)
                        .attribute("text", variables(text))
                        .attribute("onMatch", acceptOnMatch ? "ACCEPT" : "DENY")
                        .attribute("onMismatch", "NEUTRAL");
                break;
            }
            case "org.apache.log4j.varia.DenyAllFilter":
                c = new Component("DenyAllFilter", key);
                break;
            default: {
                String reason = "The filter " + className + " is not converted; port it to Log4j 2 by hand";
                issues.accept("appender " + appender.name + " filter", reason);
                pendingNotes.add(new Note(reason, originals(filter)));
                return null;
            }
        }
        for (Log4j1Element.Param param : filter.unusedParams()) {
            unsupported(c, "appender " + appender.name + " filter." + param.name, param.original,
                    "Log4j 2's " + c.type + " has no counterpart of the " + param.name + " option");
        }
        return c;
    }

    private void unsupported(Log4j1Element appender, Component c, String option, String reason) {
        Log4j1Element.Param param = null;
        for (Log4j1Element.Param p : appender.params.values()) {
            if (p.name.equalsIgnoreCase(option)) {
                param = p;
            }
        }
        unsupported(c, setting(appender, option), param == null ? option : param.original, reason);
    }

    private void unsupported(Component c, String setting, String original, String reason) {
        issues.accept(setting, reason);
        c.notes.add(new Note(reason, singletonList(original)));
    }

    private static String setting(Log4j1Element appender, String option) {
        return "appender " + appender.name + " " + option;
    }

    private static String denyIfNeutral(@Nullable String result) {
        // NEUTRAL is the default onMatch of Log4j 2 filters
        return result == null || "NEUTRAL".equals(result) ? "DENY" : result;
    }

    /**
     * The lines that declare a layout or filter: in the properties format its options are lines of their own.
     */
    private static List<String> originals(Log4j1Element element) {
        List<String> lines = new ArrayList<>();
        lines.add(element.original);
        for (Log4j1Element.Param param : element.params.values()) {
            if (!element.original.contains(param.original)) {
                lines.add(param.original);
            }
        }
        return lines;
    }

    private static @Nullable String variablesOrNull(@Nullable String value) {
        return value == null ? null : variables(value);
    }

}
