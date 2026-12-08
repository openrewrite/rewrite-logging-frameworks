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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Collections.emptyList;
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

    private static final Set<String> FILE_APPENDERS = new HashSet<>(Arrays.asList(
            "org.apache.log4j.FileAppender", "org.apache.log4j.RollingFileAppender", "org.apache.log4j.DailyRollingFileAppender"));

    private static final Pattern DATE_CONVERTER = Pattern.compile("(%-?[0-9.]*(?:d|date)\\{)([^}]*)(})");

    /**
     * The most letters {@code java.time.format.DateTimeFormatter}, which Log4j 2.25 and later format dates with, takes
     * for a field. Log4j 1 uses {@code SimpleDateFormat}, which takes any number. {@code S} is the milliseconds for
     * {@code SimpleDateFormat} and a fraction of a second for {@code DateTimeFormatter}, which agree at three letters.
     */
    private static final Map<Character, Integer> MAX_LETTERS = new HashMap<>();

    static {
        for (char c : "smHhKkd".toCharArray()) {
            MAX_LETTERS.put(c, 2);
        }
        MAX_LETTERS.put('a', 1);
        MAX_LETTERS.put('D', 3);
        MAX_LETTERS.put('E', 4);
        MAX_LETTERS.put('S', 3);
    }

    private static final Pattern VARIABLE = Pattern.compile("\\$\\{([^}:$]+)}");

    /**
     * Receives the setting and the reason for everything that is not converted.
     */
    /**
     * The notes of the configuration as a whole, for what has no element of its own to carry a note.
     */
    private final List<Note> notes;

    Log4j1ToLog4j2Mapper(List<Note> notes) {
        this.notes = notes;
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
     * @param setting where the level is configured, named in the TODO comment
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
        if (level.replace(" ", "").equalsIgnoreCase("TRACE#org.apache.log4j.xml.XLevel")) {
            notes.add(new Note("The level " + level + " of " + setting + " lies just below DEBUG; TRACE is used in its " +
                               "place, which also lets events at TRACE through", emptyList()));
            return "TRACE";
        }
        if (level.contains("#")) {
            notes.add(new Note("The custom level " + level + " of " + setting + " has no Log4j 2 equivalent; DEBUG is used in its place",
                    emptyList()));
            return "DEBUG";
        }
        String upper = level.toUpperCase(Locale.ROOT);
        if (!LEVELS.contains(upper)) {
            // Log4j 1 falls back to DEBUG for an unknown level
            notes.add(new Note("Log4j 1 read the unknown level " + level + " of " + setting + " as DEBUG", emptyList()));
            return "DEBUG";
        }
        return upper;
    }

    Component appender(Log4j1Element appender) {
        String name = Objects.requireNonNull(appender.name);
        String className = appender.className == null ? "" : appender.className.trim();
        if (FILE_APPENDERS.contains(className) && appender.get("File", "").isEmpty()) {
            return unsupportedAppender(appender, "Log4j 1 never opens the appender " + name + ", which names no File");
        }
        Component c;
        switch (className) {
            case "org.apache.log4j.ConsoleAppender":
                c = new Component("Console", name).attribute("name", name);
                String target = appender.get("Target");
                if ("System.err".equalsIgnoreCase(target)) {
                    c.attribute("target", "SYSTEM_ERR");
                } else if (target != null && target.contains("${")) {
                    unsupported(appender, c, "Target", "Log4j 2 takes SYSTEM_OUT or SYSTEM_ERR as the target, which a " +
                                                       "variable holding System.out or System.err doesn't set");
                } else if (target != null && !"System.out".equalsIgnoreCase(target)) {
                    unsupported(appender, c, "Target", "Log4j 1 writes to System.out for the unknown target " + target);
                }
                c.attribute("follow", booleanOption(appender.get("Follow")));
                c.attribute("immediateFlush", booleanOption(appender.get("ImmediateFlush")));
                break;
            case "org.apache.log4j.FileAppender":
                c = new Component("File", name).attribute("name", name);
                fileAttributes(appender, c);
                break;
            case "org.apache.log4j.RollingFileAppender": {
                c = new Component("RollingFile", name).attribute("name", name);
                String fileName = fileAttributes(appender, c);
                c.attributes.put("filePattern", literalInPattern(fileName) + ".%i");
                // A size in bytes, which Log4j 1 also takes as MaximumFileSize
                String maxFileSize = appender.get("MaxFileSize");
                String maximumFileSize = appender.get("MaximumFileSize");
                String size = maxFileSize != null ? maxFileSize : maximumFileSize != null ? maximumFileSize : "10 MB";
                c.child(new Component("Policies", "policies")
                        .child(new Component("SizeBasedTriggeringPolicy", "size").attribute("size", variables(size))));
                String maxBackupIndex = appender.get("MaxBackupIndex", "1");
                if ("0".equals(maxBackupIndex)) {
                    unsupported(appender, c, "MaxBackupIndex",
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
                if (datePattern.contains("${")) {
                    unsupported(appender, c, "DatePattern", "The file pattern takes Log4j 1's default DatePattern " +
                                                            "'.'yyyy-MM-dd until the pattern the variable holds is written in by hand");
                    datePattern = "'.'yyyy-MM-dd";
                }
                c.attributes.put("filePattern", literalInPattern(fileName) + filePatternDate(datePattern));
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
                c.attribute("blocking", booleanOption(appender.get("Blocking")));
                c.attribute("includeLocation", booleanOption(appender.get("LocationInfo")));
                for (int i = 0; i < appender.appenderRefs.size(); i++) {
                    String ref = appender.appenderRefs.get(i);
                    c.child(new Component("AppenderRef", "appenderRef" + (i + 1)).attribute("ref", ref));
                }
                break;
            case "org.apache.log4j.net.SyslogAppender": {
                c = new Component("Syslog", name).attribute("name", name);
                String host = appender.get("SyslogHost");
                String port = "514";
                if (host != null) {
                    // As SyslogWriter, which reads host:port, unless the host is an IPv6 address without brackets
                    String masked = maskVariables(host);
                    int colon = masked.lastIndexOf(':');
                    if (colon > 0 && (masked.contains("[") ? colon > masked.lastIndexOf(']') : masked.indexOf(':') == colon)) {
                        port = host.substring(colon + 1);
                        host = host.substring(0, colon);
                    }
                    if (host.startsWith("[") && host.endsWith("]")) {
                        host = host.substring(1, host.length() - 1);
                    }
                    c.attribute("host", variables(host));
                }
                c.attribute("port", variables(port));
                c.attribute("protocol", "UDP");
                // Log4j 1 logs to the USER facility unless set otherwise, Log4j 2 to LOCAL0
                String facility = appender.get("Facility", "USER");
                c.attribute("facility", facility.contains("${") ? variables(facility) : facility.toUpperCase(Locale.ROOT));
                if (appender.layout != null) {
                    c.notes.add(new Note("Log4j 2's Syslog appender formats messages with its own syslog layout, so this Log4j 1 layout is left out",
                            singletonList(appender.layout.original)));
                    appender.layout = null;
                }
                break;
            }
            default:
                return unsupportedAppender(appender, className.isEmpty() ?
                        "The appender " + name + " declares no class" :
                        className.startsWith("org.apache.log4j.") ?
                                "The Log4j 1 appender " + className + " is not converted; configure its Log4j 2 counterpart by hand" :
                                "The appender class " + className + " is not a Log4j 2 plugin; port it to Log4j 2 by hand");
        }
        c.comments.addAll(appender.comments);
        if ("Null".equals(c.type)) {
            // Log4j 1's NullAppender discards every event, so its layout, filters and threshold have no effect
            return c;
        }

        Component layout = appender.layout == null ? null : layout(appender, appender.layout, c);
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
            Component f = filter(appender, filter, c);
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

        for (Map.Entry<String, List<String>> child : appender.unsupportedChildren.entrySet()) {
            String reason = "Log4j 2 has no counterpart of the " + child.getKey() + " of " + className;
            c.notes.add(new Note(reason, child.getValue()));
        }
        for (Log4j1Element.Param param : appender.unusedParams()) {
            unsupported(c, param.original,
                    "Log4j 2's " + c.type + " appender has no counterpart of the " + param.name + " option");
        }
        return c;
    }

    /**
     * The text with the inside of each {@code ${...}} replaced, so that the colons left are outside of variables.
     */
    private static String maskVariables(String text) {
        StringBuilder s = new StringBuilder(text);
        Matcher m = VARIABLE.matcher(text);
        while (m.find()) {
            for (int i = m.start(); i < m.end(); i++) {
                s.setCharAt(i, 'x');
            }
        }
        return s.toString();
    }

    /**
     * A boolean option as Log4j 1 reads it: {@code true} or {@code false} in any case, or a variable. Log4j 1 ignores any
     * other value, so it is left out.
     */
    private static @Nullable String booleanOption(@Nullable String value) {
        if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
            return value.toLowerCase(Locale.ROOT);
        }
        return value != null && value.contains("${") ? variables(value) : null;
    }

    /**
     * As Log4j 1's {@code OptionConverter.toBoolean}, which takes the default for any value other than true or false.
     */
    private static boolean toBoolean(@Nullable String value, boolean defaultValue) {
        if ("true".equalsIgnoreCase(value)) {
            return true;
        }
        if ("false".equalsIgnoreCase(value)) {
            return false;
        }
        return defaultValue;
    }

    private Component unsupportedAppender(Log4j1Element appender, String reason) {
        Component unsupported = new Component(null, Objects.requireNonNull(appender.name));
        unsupported.comments.addAll(appender.comments);
        unsupported.notes.add(new Note(reason, appender.originalLines));
        return unsupported;
    }

    /**
     * The options that {@code FileAppender} and its subclasses share. Returns the file name.
     */
    private String fileAttributes(Log4j1Element appender, Component c) {
        String fileName = variables(appender.get("File", ""));
        c.attributes.put("fileName", fileName);
        c.attribute("append", booleanOption(appender.get("Append")));
        String bufferedIo = booleanOption(appender.get("BufferedIO"));
        String immediateFlush = booleanOption(appender.get("ImmediateFlush"));
        if ("true".equals(bufferedIo)) {
            c.attributes.put("bufferedIo", "true");
            // Log4j 1's FileAppender turns off immediate flush when it buffers
            immediateFlush = "false";
        } else if (bufferedIo != null && !"false".equals(bufferedIo)) {
            // Log4j 2 warns of its default buffer size when bufferedIo is false, and flushing every event, as it does
            // by default, writes as unbuffered Log4j 1 did
            c.attributes.put("bufferedIo", bufferedIo);
        }
        // Log4j 1 only buffers with BufferedIO, and Log4j 2 warns of a buffer size without it
        String bufferSize = appender.get("BufferSize");
        if (c.attributes.containsKey("bufferedIo") && !"false".equalsIgnoreCase(c.attributes.get("bufferedIo"))) {
            c.attribute("bufferSize", variablesOrNull(bufferSize));
        }
        c.attribute("immediateFlush", immediateFlush);
        return fileName;
    }

    /**
     * A Log4j 1 conversion pattern for Log4j 2, with the date patterns of its {@code %d} converters fit for
     * {@code DateTimeFormatter}.
     */
    static String conversionPattern(String pattern) {
        Matcher m = DATE_CONVERTER.matcher(pattern);
        StringBuffer s = new StringBuffer();
        while (m.find()) {
            m.appendReplacement(s, Matcher.quoteReplacement(m.group(1) + dateFormat(m.group(2)) + m.group(3)));
        }
        m.appendTail(s);
        // Log4j 1 prints nothing for an empty NDC, where Log4j 2's %x prints []
        return NDC_CONVERTER.matcher(s).replaceAll("%$1notEmpty{%x}");
    }

    /**
     * Escapes a brace after a converter that takes no options from PatternLayout, which prints the brace, where Log4j 2
     * would read options from it, as in {@code %p{%F:%L}}. Only {@code %c}, {@code %C}, {@code %d} and {@code %X} take
     * options in PatternLayout, while EnhancedPatternLayout reads them after any converter.
     */
    static String literalBraces(String pattern) {
        return BRACE_AFTER_CONVERTER.matcher(pattern).replaceAll("$1\\\\{");
    }

    private static final Pattern BRACE_AFTER_CONVERTER = Pattern.compile("(?<!%)(%-?\\d*(?:\\.\\d+)?[FlLmMnprtx])\\{");

    private static final Pattern NDC_CONVERTER = Pattern.compile("(?<!%)%(-?\\d*(?:\\.\\d+)?)x(?![{\\w])");

    /**
     * A date format of Log4j 1's {@code %d} converter or {@code DateLayout} for Log4j 2's {@code %d}. Log4j 1 takes
     * the names {@code ISO8601}, {@code ABSOLUTE} and {@code DATE} in any case, and its {@code ISO8601} separates the
     * date and the time with a space, as Log4j 2's {@code DEFAULT} does, where Log4j 2's {@code ISO8601} has a
     * {@code T}.
     */
    static String dateFormat(String format) {
        String name = format.trim().toUpperCase(Locale.ROOT);
        if ("ISO8601".equals(name)) {
            return "DEFAULT";
        }
        if ("ABSOLUTE".equals(name) || "DATE".equals(name)) {
            return name;
        }
        return datePattern(format);
    }

    /**
     * Shortens the runs of letters that {@code SimpleDateFormat} takes and {@code DateTimeFormatter} rejects, such as
     * {@code sss} or {@code aa}, outside quoted text, and widens {@code S} to the milliseconds it prints.
     */
    static String datePattern(String pattern) {
        if (pattern.contains("${")) {
            return pattern;
        }
        StringBuilder s = new StringBuilder();
        boolean quoted = false;
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '\'') {
                quoted = !quoted;
                s.append(c);
                i++;
                continue;
            }
            int run = 1;
            while (i + run < pattern.length() && pattern.charAt(i + run) == c) {
                run++;
            }
            Integer max = quoted ? null : MAX_LETTERS.get(c);
            if (max != null && run > max && c != 'a' && c != 'E') {
                // SimpleDateFormat pads a number to the length of the run, as with seconds in "sss"
                String zeros = String.join("", Collections.nCopies(run - max, "0"));
                if (s.length() > 0 && s.charAt(s.length() - 1) == '\'') {
                    s.insert(s.length() - 1, zeros);
                } else {
                    s.append('\'').append(zeros).append('\'');
                }
            }
            int letters = max == null ? run : Math.min(run, max);
            if (c == 'S' && !quoted && run < 3) {
                // SimpleDateFormat prints the milliseconds for "S", where DateTimeFormatter prints tenths of a second
                letters = 3;
            }
            for (int k = 0; k < letters; k++) {
                s.append(c);
            }
            i += run;
        }
        return s.toString();
    }

    /**
     * The file name as literal text of a {@code filePattern}, in which {@code %} starts a converter, as in a file name
     * such as {@code %HOME%/logs/app.log} that Log4j 1 reads as written.
     */
    private static String literalInPattern(String fileName) {
        return fileName.replace("%", "%%");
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
                    // An unterminated quote runs to the end of the pattern
                    tokens.add(new String[]{"literal", datePattern.substring(i), datePattern.substring(i + 1)});
                    break;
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
        StringBuilder date = new StringBuilder();
        for (int t = first; t <= last; t++) {
            date.append(tokens.get(t)[1]);
        }
        s.append("%d{").append(datePattern(date.toString())).append('}');
        for (int t = last + 1; t < tokens.size(); t++) {
            s.append(tokens.get(t)[2].replace("%", "%%"));
        }
        return s.toString();
    }

    private @Nullable Component layout(Log4j1Element appender, Log4j1Element layout, Component appenderComponent) {
        String className = layout.className == null ? "" : layout.className.trim();
        Component c;
        switch (className) {
            case "org.apache.log4j.PatternLayout":
            case "org.apache.log4j.EnhancedPatternLayout": {
                String pattern = layout.text("ConversionPattern") == null ? "%m%n" : layout.text("ConversionPattern");
                if ("org.apache.log4j.PatternLayout".equals(className)) {
                    pattern = literalBraces(pattern);
                }
                c = new Component("PatternLayout", "layout").attribute("pattern", conversionPattern(variables(pattern)));
                break;
            }
            case "org.apache.log4j.SimpleLayout":
                c = new Component("PatternLayout", "layout").attribute("pattern", "%p - %m%n");
                break;
            case "org.apache.log4j.TTCCLayout": {
                StringBuilder pattern = new StringBuilder();
                // Configured without a DateFormat, DateLayout.activateOptions() leaves TTCCLayout printing no time
                String dateFormat = layout.get("DateFormat", "NULL");
                String timeZone = layout.get("TimeZone");
                if ("RELATIVE".equalsIgnoreCase(dateFormat)) {
                    pattern.append("%r ");
                } else if (!"NULL".equalsIgnoreCase(dateFormat)) {
                    pattern.append("%d{").append(dateFormat(dateFormat)).append('}');
                    if (timeZone != null) {
                        pattern.append('{').append(timeZone).append('}');
                    }
                    pattern.append(' ');
                }
                if (toBoolean(layout.get("ThreadPrinting"), true)) {
                    pattern.append("[%t] ");
                }
                pattern.append("%p ");
                if (toBoolean(layout.get("CategoryPrefixing"), true)) {
                    pattern.append("%c ");
                }
                if (toBoolean(layout.get("ContextPrinting"), true)) {
                    pattern.append("%notEmpty{%x }");
                }
                pattern.append("- %m%n");
                c = new Component("PatternLayout", "layout").attribute("pattern", variables(pattern.toString()));
                break;
            }
            case "org.apache.log4j.HTMLLayout":
                c = new Component("HtmlLayout", "layout")
                        .attribute("title", variablesOrNull(layout.get("Title")))
                        .attribute("locationInfo", booleanOption(layout.get("LocationInfo")));
                break;
            default: {
                String reason = "org.apache.log4j.xml.XMLLayout".equals(className) ?
                        "Log4j 2 Core has no equivalent of Log4j 1's XMLLayout; the appender uses Log4j 2's default layout until one is chosen" :
                        "The layout " + className + " is not converted; the appender uses Log4j 2's default layout until one is chosen";
                appenderComponent.notes.add(new Note(reason, originals(layout)));
                return null;
            }
        }
        for (Log4j1Element.Param param : layout.unusedParams()) {
            unsupported(appenderComponent, param.original,
                    "Log4j 2's " + c.type + " has no counterpart of the " + param.name + " option");
        }
        return c;
    }

    private @Nullable Component filter(Log4j1Element appender, Log4j1Element filter, Component appenderComponent) {
        String className = filter.className == null ? "" : filter.className.trim();
        if (filter.className != null && !className.equals(filter.className)) {
            // PropertyConfigurator loads a filter's class by the name as written, which fails with a space after it
            appenderComponent.notes.add(new Note("Log4j 1 couldn't load the filter " + className + ", whose class name is " +
                                                 "followed by a space, so it is left out here too", originals(filter)));
            return null;
        }
        String key = filter.name == null ? "filter" : filter.name.replaceAll("[^A-Za-z0-9_-]", "_");
        Component c;
        switch (className) {
            case "org.apache.log4j.varia.LevelRangeFilter": {
                // Log4j 2 orders levels the other way round, so LevelMax becomes minLevel (LOG4J2-2315)
                String levelMin = filter.get("LevelMin");
                String levelMax = filter.get("LevelMax");
                boolean acceptOnMatch = toBoolean(filter.get("AcceptOnMatch"), false);
                // A bound Log4j 1 leaves out is open; Log4j 2 before 2.21 takes ERROR for a level left out
                String minLevel = levelMax == null ? null : level(levelMax, "appender " + appender.name + " filter");
                String maxLevel = levelMin == null ? null : level(levelMin, "appender " + appender.name + " filter");
                c = new Component("LevelRangeFilter", key)
                        .attribute("minLevel", minLevel == null ? "OFF" : minLevel)
                        .attribute("maxLevel", maxLevel == null ? "ALL" : maxLevel)
                        .attribute("onMatch", acceptOnMatch ? "ACCEPT" : "NEUTRAL")
                        .attribute("onMismatch", "DENY");
                break;
            }
            case "org.apache.log4j.varia.LevelMatchFilter": {
                String levelToMatch = filter.get("LevelToMatch");
                String level = levelToMatch == null ? null : level(levelToMatch, "appender " + appender.name + " filter");
                if (level == null) {
                    // Log4j 1 lets every event through such a filter, while Log4j 2 would match ERROR
                    return null;
                }
                boolean acceptOnMatch = toBoolean(filter.get("AcceptOnMatch"), true);
                c = new Component("LevelMatchFilter", key)
                        .attribute("level", level)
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
                boolean acceptOnMatch = toBoolean(filter.get("AcceptOnMatch"), true);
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
                appenderComponent.notes.add(new Note(reason, originals(filter)));
                return null;
            }
        }
        for (Log4j1Element.Param param : filter.unusedParams()) {
            unsupported(appenderComponent, param.original,
                    "Log4j 2's " + c.type + " has no counterpart of the " + param.name + " option");
        }
        return c;
    }

    private void unsupported(Log4j1Element appender, Component c, String option, String reason) {
        unsupported(c, Objects.requireNonNull(appender.param(option)).original, reason);
    }

    private static void unsupported(Component c, String original, String reason) {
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
