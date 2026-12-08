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
import org.openrewrite.java.logging.log4j.Log4j2Config.LoggerConfig;
import org.openrewrite.java.logging.log4j.Log4j2Config.Note;
import org.openrewrite.internal.PropertyPlaceholderHelper;
import org.openrewrite.properties.tree.Properties;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.util.*;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;

/**
 * Reads a Log4j 1.x {@code log4j.properties} the way Log4j 1's {@code PropertyConfigurator} does.
 */
final class Log4j1PropertiesReader {

    private static final String APPENDER_PREFIX = "log4j.appender.";
    private static final String LOGGER_PREFIX = "log4j.logger.";
    private static final String CATEGORY_PREFIX = "log4j.category.";
    private static final String ADDITIVITY_PREFIX = "log4j.additivity.";
    static final String NO_RENDERERS = "Log4j 2 has no renderers; format the object in a Message or layout instead";
    private static final String ROOT_LOGGER = "log4j.rootLogger";
    private static final String ROOT_CATEGORY = "log4j.rootCategory";

    private Log4j1PropertiesReader() {
    }

    /**
     * Whether the file declares a Log4j 1 root logger, logger or appender.
     */
    static boolean isLog4j1(Properties.File file) {
        for (Properties.Content content : file.getContent()) {
            if (content instanceof Properties.Entry) {
                String key = key((Properties.Entry) content);
                if (ROOT_LOGGER.equals(key) || ROOT_CATEGORY.equals(key) ||
                    key.startsWith(LOGGER_PREFIX) || key.startsWith(CATEGORY_PREFIX) || key.startsWith(APPENDER_PREFIX)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Whether the file holds nothing but Log4j 1 settings and the variables they use, as Hive's
     * {@code hive-log4j.properties} does, so the whole file can be replaced.
     */
    static boolean onlyLog4jSettings(Properties.File file) {
        StringBuilder values = new StringBuilder();
        for (Properties.Content content : file.getContent()) {
            if (content instanceof Properties.Entry) {
                values.append(((Properties.Entry) content).getValue().getText()).append('\n');
            }
        }
        String text = values.toString();
        for (Properties.Content content : file.getContent()) {
            if (content instanceof Properties.Entry) {
                String key = key((Properties.Entry) content);
                if (!key.startsWith("log4j.") && !text.contains("${" + key + "}")) {
                    return false;
                }
            }
        }
        return true;
    }

    static Log4j2Config read(Properties.File file) {
        java.util.Properties values = new java.util.Properties();
        try {
            values.load(new StringReader(file.printAll()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Log4j2Config config = new Log4j2Config();
        Log4j1ToLog4j2Mapper mapper = new Log4j1ToLog4j2Mapper(config.notes);

        Map<String, Log4j1Element> appenders = new LinkedHashMap<>();
        List<String> dottedNames = dottedAppenderNames(values);
        Map<String, List<String>> loggerComments = new HashMap<>();
        List<String> rootComments = new ArrayList<>();
        List<String> pending = new ArrayList<>();
        boolean seenEntry = false;
        for (Properties.Content content : file.getContent()) {
            if (content instanceof Properties.Comment) {
                String message = comment(((Properties.Comment) content).getMessage());
                if (!seenEntry && content.getPrefix().contains("\n\n")) {
                    // A comment block that is separated from what follows it is the file's header
                    config.header.addAll(pending);
                    pending.clear();
                }
                pending.add(message);
                continue;
            }
            if (!(content instanceof Properties.Entry)) {
                continue;
            }
            Properties.Entry entry = (Properties.Entry) content;
            if (!seenEntry && !pending.isEmpty() && entry.getPrefix().contains("\n\n")) {
                config.header.addAll(pending);
                pending.clear();
            }
            seenEntry = true;
            String key = key(entry);
            // Log4j 1 sets a text option, such as a conversion pattern ending in a newline, without trimming it
            String value = values.getProperty(key, "");
            String original = key + "=" + value.trim();

            if (ROOT_LOGGER.equals(key) || ROOT_CATEGORY.equals(key)) {
                rootComments.addAll(pending);
            } else if (key.startsWith(LOGGER_PREFIX) || key.startsWith(CATEGORY_PREFIX) || key.startsWith(ADDITIVITY_PREFIX)) {
                loggerComments.computeIfAbsent(key.substring(key.indexOf('.', "log4j.".length()) + 1), k -> new ArrayList<>())
                        .addAll(pending);
            } else if (key.startsWith(APPENDER_PREFIX)) {
                appender(appenders, key, value, original, dottedNames).comments.addAll(pending);
            } else if ("log4j.debug".equals(key) || "log4j.configDebug".equals(key)) {
                config.header.addAll(pending);
                // As OptionConverter.toBoolean(value, true)
                if (!"false".equalsIgnoreCase(value.trim())) {
                    config.status = "debug";
                }
            } else if ("log4j.threshold".equals(key)) {
                config.header.addAll(pending);
                String level = mapper.level(value, key);
                if (level != null) {
                    config.filters.add(new Component("ThresholdFilter", "threshold").attribute("level", level));
                }
            } else if (key.startsWith("log4j.") && !usedAsVariable(key, values)) {
                String reason = key.startsWith("log4j.renderer.") || key.startsWith("log4j.throwableRenderer") ?
                        NO_RENDERERS :
                        "Log4j 2 has no counterpart of " + key;
                config.header.addAll(pending);
                config.notes.add(new Note(reason, singletonList(original)));
            } else {
                String property = Log4j1ToLog4j2Mapper.variables(value);
                config.properties.put(key, usedInConversionPattern(key, values) ?
                        Log4j1ToLog4j2Mapper.conversionPattern(Log4j1ToLog4j2Mapper.literalBraces(property)) : property);
                if (!pending.isEmpty()) {
                    config.propertyComments.put(key, new ArrayList<>(pending));
                }
            }
            pending.clear();
        }
        config.trailer.addAll(pending);

        // Root logger: log4j.rootLogger wins over log4j.rootCategory
        String rootKey = values.containsKey(ROOT_LOGGER) ? ROOT_LOGGER : ROOT_CATEGORY;
        Set<String> referenced = new LinkedHashSet<>();
        config.root.comments.addAll(rootComments);
        loggerValue(config, config.root, values.getProperty(rootKey, "").trim(), rootKey, mapper, referenced, values);

        // Loggers, in the order the file declares them
        for (String key : orderedKeys(file)) {
            String name;
            if (key.startsWith(LOGGER_PREFIX)) {
                name = key.substring(LOGGER_PREFIX.length());
            } else if (key.startsWith(CATEGORY_PREFIX)) {
                name = key.substring(CATEGORY_PREFIX.length());
            } else {
                continue;
            }
            LoggerConfig logger = config.logger(name);
            List<String> comments = loggerComments.remove(name);
            if (comments != null) {
                logger.comments.addAll(comments);
            }
            loggerValue(config, logger, values.getProperty(key, "").trim(), key, mapper, referenced, values);
            String additivity = values.getProperty(ADDITIVITY_PREFIX + name);
            if (additivity != null && "false".equalsIgnoreCase(additivity.trim())) {
                logger.additivity = "false";
            }
        }

        convertAppenders(config, appenders, referenced, mapper);
        return config;
    }

    /**
     * Substitutes the variables of a value from the file's own properties, as Log4j 1 does when no system property
     * of that name is set. A variable that is not defined becomes empty.
     */
    private static String resolve(String value, java.util.Properties values) {
        return new PropertyPlaceholderHelper("${", "}", null).replacePlaceholders(value,
                name -> values.getProperty(name, ""));
    }

    /**
     * The key as {@code java.util.Properties} reads it, with its escapes decoded, as in
     * {@code log4j.logger.org.apache.spark.repl.SparkIMain\$exprTyper}.
     */
    private static String key(Properties.Entry entry) {
        String raw = entry.getKey().trim();
        if (raw.indexOf('\\') < 0) {
            return raw;
        }
        java.util.Properties p = new java.util.Properties();
        try {
            p.load(new StringReader(raw + "="));
        } catch (IOException e) {
            return raw;
        }
        return p.isEmpty() ? raw : p.stringPropertyNames().iterator().next();
    }

    /**
     * Whether a value of the file uses the key as a variable, as {@code ${log4j.ConversionPattern}}, which Log4j 1
     * resolves from the file's properties whatever their names.
     */
    private static boolean usedAsVariable(String key, java.util.Properties values) {
        for (String name : values.stringPropertyNames()) {
            if (values.getProperty(name).contains("${" + key + "}")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether a conversion pattern of the file uses the key as a variable, so that its value is a pattern too.
     */
    private static boolean usedInConversionPattern(String key, java.util.Properties values) {
        for (String name : values.stringPropertyNames()) {
            if (name.toLowerCase(Locale.ROOT).endsWith(".conversionpattern") &&
                values.getProperty(name).contains("${" + key + "}")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Converts the appenders. Log4j 1 only creates the appenders a logger refers to, while Log4j 2 creates every
     * appender it declares, so the others are written out commented.
     */
    private static boolean hasAppenderRef(Component appender) {
        for (Component child : appender.children) {
            if ("AppenderRef".equals(child.type)) {
                return true;
            }
        }
        return false;
    }

    static void convertAppenders(Log4j2Config config, Map<String, Log4j1Element> appenders, Set<String> referenced,
                                 Log4j1ToLog4j2Mapper mapper) {
        if (config.root.level == null && config.root.levelAndRefs == null) {
            // Log4j 1's root logger is at DEBUG unless set otherwise, Log4j 2's at ERROR
            config.root.level = "DEBUG";
        }
        // An AsyncAppender refers to the appenders it wraps
        Deque<String> work = new ArrayDeque<>(referenced);
        Set<String> used = new LinkedHashSet<>();
        while (!work.isEmpty()) {
            String name = work.pop();
            if (used.add(name) && appenders.containsKey(name)) {
                work.addAll(appenders.get(name).appenderRefs);
            }
        }
        Set<String> dropped = new HashSet<>();
        for (String name : used) {
            if (!appenders.containsKey(name)) {
                config.notes.add(new Note("A logger refers to the appender " + name + ", which is not declared", emptyList()));
                dropped.add(name);
            }
        }
        for (Log4j1Element appender : appenders.values()) {
            Component c = mapper.appender(appender);
            if (c.type == null) {
                dropped.add(Objects.requireNonNull(appender.name));
            } else if (!used.contains(appender.name)) {
                if (config.dynamicAppenderRefs) {
                    // Created only once an event reaches it, as Log4j 1 creates only the appenders a logger names
                    if ("File".equals(c.type) || "RollingFile".equals(c.type)) {
                        c.attributes.put("createOnDemand", "true");
                    }
                } else {
                    c.disabled = "No logger refers to this appender, so Log4j 1 never created it. Remove the comments to use it.";
                }
            }
            config.appenders.add(c);
        }
        config.removeAppenderRefs(dropped);
        // An AsyncAppender whose appenders were all left out passes events nowhere
        for (boolean changed = true; changed; ) {
            changed = false;
            for (int i = 0; i < config.appenders.size(); i++) {
                Component c = config.appenders.get(i);
                if ("Async".equals(c.type) && !hasAppenderRef(c)) {
                    config.appenders.set(i, mapper.unsupportedAppender(appenders.get(c.key),
                            "The AsyncAppender " + c.key + " passes events to no appender that Log4j 2 has"));
                    config.removeAppenderRefs(singleton(c.key));
                    changed = true;
                }
            }
        }
    }

    private static void loggerValue(Log4j2Config config, LoggerConfig logger, String value, String key,
                                    Log4j1ToLog4j2Mapper mapper, Set<String> referenced, java.util.Properties values) {
        if (value.contains("${")) {
            // Log4j 1 substitutes before it splits the value, so a variable may hold the level and the appenders, as
            // in log4j.rootLogger=${hadoop.root.logger}. A system property may name other appenders at run time.
            logger.levelAndRefs = Log4j1ToLog4j2Mapper.variables(value);
            config.dynamicAppenderRefs = true;
            value = resolve(value, values).trim();
        }
        // PropertyConfigurator#parseCategory
        StringTokenizer st = new StringTokenizer(value, ",");
        if (!(value.startsWith(",") || value.isEmpty()) && st.hasMoreTokens()) {
            String level = st.nextToken();
            if (logger.levelAndRefs == null) {
                logger.level = mapper.level(level, key);
            }
        }
        while (st.hasMoreTokens()) {
            String appender = st.nextToken().trim();
            if (!appender.isEmpty() && !logger.appenderRefs.contains(appender)) {
                logger.appenderRefs.add(appender);
                referenced.add(appender);
            }
        }
    }

    private static List<String> orderedKeys(Properties.File file) {
        Set<String> keys = new LinkedHashSet<>();
        for (Properties.Content content : file.getContent()) {
            if (content instanceof Properties.Entry) {
                keys.add(key((Properties.Entry) content));
            }
        }
        return new ArrayList<>(keys);
    }

    /**
     * The names with dots of the appenders the loggers refer to, longest first. PropertyConfigurator reads the options
     * of an appender under the name a logger refers to it by, so {@code log4j.appender.system.out} declares the
     * appender {@code system.out}.
     */
    private static List<String> dottedAppenderNames(java.util.Properties values) {
        Set<String> names = new HashSet<>();
        for (String key : values.stringPropertyNames()) {
            if (ROOT_LOGGER.equals(key) || ROOT_CATEGORY.equals(key) || key.startsWith(LOGGER_PREFIX) || key.startsWith(CATEGORY_PREFIX)) {
                String[] tokens = resolve(values.getProperty(key), values).split(",");
                for (int i = 1; i < tokens.length; i++) {
                    if (tokens[i].trim().contains(".")) {
                        names.add(tokens[i].trim());
                    }
                }
            }
        }
        List<String> longestFirst = new ArrayList<>(names);
        longestFirst.sort(Comparator.comparingInt(String::length).reversed());
        return longestFirst;
    }

    private static Log4j1Element appender(Map<String, Log4j1Element> appenders, String key, String value, String original,
                                          List<String> dottedNames) {
        String rest = key.substring(APPENDER_PREFIX.length());
        int dot = rest.indexOf('.');
        for (String dotted : dottedNames) {
            if (rest.equals(dotted) || rest.startsWith(dotted + ".")) {
                dot = rest.equals(dotted) ? -1 : dotted.length();
                break;
            }
        }
        String name = dot < 0 ? rest : rest.substring(0, dot);
        Log4j1Element appender = appenders.get(name);
        if (appender == null || dot < 0 && appender.className == null) {
            Log4j1Element declared = new Log4j1Element(dot < 0 ? value : null, original);
            if (appender != null) {
                // Options listed before the class
                declared.params.putAll(appender.params);
                declared.layout = appender.layout;
                declared.filters.addAll(appender.filters);
                declared.comments.addAll(appender.comments);
                declared.unsupportedChildren.putAll(appender.unsupportedChildren);
                declared.originalLines.addAll(appender.originalLines);
            }
            declared.name = name;
            appenders.put(name, declared);
            appender = declared;
        }
        appender.originalLines.add(original);
        if (dot < 0) {
            return appender;
        }
        String option = rest.substring(dot + 1);
        int optionDot = option.indexOf('.');
        String head = optionDot < 0 ? option : option.substring(0, optionDot);
        if ("layout".equalsIgnoreCase(head)) {
            if (optionDot < 0) {
                Log4j1Element layout = new Log4j1Element(value, original);
                if (appender.layout != null) {
                    layout.params.putAll(appender.layout.params);
                }
                appender.layout = layout;
            } else {
                if (appender.layout == null) {
                    appender.layout = new Log4j1Element(null, original);
                }
                appender.layout.param(option.substring(optionDot + 1), value, original);
            }
        } else if ("filter".equals(head) && optionDot > 0) {
            String filterOption = option.substring(optionDot + 1);
            int filterDot = filterOption.indexOf('.');
            String id = filterDot < 0 ? filterOption : filterOption.substring(0, filterDot);
            Log4j1Element filter = filter(appender, id, filterDot < 0 ? value : null, original);
            if (filterDot > 0) {
                filter.param(filterOption.substring(filterDot + 1), value, original);
            }
        } else if (optionDot < 0 && !"errorhandler".equalsIgnoreCase(head)) {
            appender.param(option, value, original);
        } else {
            appender.unsupportedChildren.computeIfAbsent(head, k -> new ArrayList<>()).add(original);
        }
        return appender;
    }

    private static Log4j1Element filter(Log4j1Element appender, String id, @Nullable String className, String original) {
        for (int i = 0; i < appender.filters.size(); i++) {
            Log4j1Element filter = appender.filters.get(i);
            if (id.equals(filter.name)) {
                if (className != null) {
                    Log4j1Element declared = new Log4j1Element(className, original);
                    declared.name = id;
                    declared.params.putAll(filter.params);
                    appender.filters.set(i, declared);
                    return declared;
                }
                return filter;
            }
        }
        Log4j1Element filter = new Log4j1Element(className, original);
        filter.name = id;
        appender.filters.add(filter);
        // Log4j 1 applies the filters in the order of their identifiers
        appender.filters.sort(Comparator.comparing(f -> Objects.requireNonNull(f.name)));
        return filter;
    }

    private static String comment(String message) {
        String text = message.startsWith(" ") ? message.substring(1) : message;
        return text.replaceAll("\\s+$", "");
    }
}
