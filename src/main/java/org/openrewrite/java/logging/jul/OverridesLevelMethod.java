/*
 * Copyright 2024 the original author or authors.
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
package org.openrewrite.java.logging.jul;

import org.openrewrite.java.template.Matcher;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Matches a logger on which `log(Level, message)` and the method named after the level may do different things.
 * That is `super`, as `super.info(message)` comes back to the `log` of the class itself, and any logger whose type
 * overrides a method named after a level, as that method may well be the caller.
 */
public class OverridesLevelMethod implements Matcher<Expression> {
    private static final String LOGGER = "java.util.logging.Logger";
    private static final Set<String> LEVEL_METHODS = new HashSet<>(Arrays.asList(
            "finest", "finer", "fine", "config", "info", "warning", "severe"));

    @Override
    public boolean matches(Expression logger) {
        if (isSuper(logger)) {
            return true;
        }
        JavaType.FullyQualified type = TypeUtils.asFullyQualified(logger.getType());
        while (type != null && !TypeUtils.isOfClassType(type, LOGGER)) {
            for (JavaType.Method method : type.getMethods()) {
                if (LEVEL_METHODS.contains(method.getName())) {
                    return true;
                }
            }
            type = type.getSupertype();
        }
        // Without a path up to `Logger` nothing is known about the methods in between
        return type == null;
    }

    private static boolean isSuper(Expression logger) {
        return logger instanceof J.Identifier && "super".equals(((J.Identifier) logger).getSimpleName()) ||
               logger instanceof J.FieldAccess && "super".equals(((J.FieldAccess) logger).getSimpleName());
    }
}
