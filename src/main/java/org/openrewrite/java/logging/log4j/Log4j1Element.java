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

/**
 * A Log4j 1.x appender, layout or filter as either configuration format declares it: a class and its options.
 */
final class Log4j1Element {

    static final class Param {
        final String name;
        final String value;
        /**
         * The option as the file wrote it, quoted in a note when it can't be converted.
         */
        final String original;
        boolean used;

        Param(String name, String value, String original) {
            this.name = name;
            this.value = value;
            this.original = original;
        }
    }

    final @Nullable String className;
    final String original;
    final Map<String, Param> params = new LinkedHashMap<>();

    @Nullable
    String name;

    // Appenders only
    @Nullable
    Log4j1Element layout;
    final List<Log4j1Element> filters = new ArrayList<>();
    final List<String> appenderRefs = new ArrayList<>();
    final List<String> comments = new ArrayList<>();
    /**
     * Nested elements, such as an error handler or a rolling policy, that have no Log4j 2 counterpart, by name.
     */
    final Map<String, List<String>> unsupportedChildren = new LinkedHashMap<>();
    /**
     * Every line of the appender's declaration, quoted when the appender as a whole can't be converted.
     */
    final List<String> originalLines = new ArrayList<>();

    Log4j1Element(@Nullable String className, String original) {
        this.className = className;
        this.original = original;
    }

    void param(String name, String value, String original) {
        params.put(decapitalize(name), new Param(name, value, original));
    }

    /**
     * Looks an option up the way Log4j 1's {@code PropertySetter} does, so {@code File} and {@code file} are the same.
     */
    @Nullable
    String get(String name) {
        Param param = param(name);
        if (param == null) {
            return null;
        }
        param.used = true;
        return param.value.trim();
    }

    /**
     * Looks an option up without trimming it, as Log4j 1 sets an option of type {@code String}, such as a conversion
     * pattern ending in a newline or a space.
     */
    @Nullable
    String text(String name) {
        Param param = param(name);
        if (param == null) {
            return null;
        }
        param.used = true;
        return param.value;
    }

    @Nullable
    Param param(String name) {
        return params.get(decapitalize(name));
    }

    String get(String name, String defaultValue) {
        String value = get(name);
        return value == null ? defaultValue : value;
    }

    List<Param> unusedParams() {
        List<Param> unused = new ArrayList<>();
        for (Param param : params.values()) {
            if (!param.used) {
                unused.add(param);
            }
        }
        return unused;
    }

    private static String decapitalize(String name) {
        // java.beans.Introspector#decapitalize
        if (name.length() > 1 && Character.isUpperCase(name.charAt(1)) && Character.isUpperCase(name.charAt(0))) {
            return name;
        }
        return name.isEmpty() ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }
}
