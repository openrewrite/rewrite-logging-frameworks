/*
 * Copyright 2025 the original author or authors.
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
package org.openrewrite.java.logging;

import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;

import java.time.Duration;
import java.util.List;

public class ArgumentArrayToVarargs extends Recipe {
    // Match logger methods that end with Object[] - but we'll verify if it's varargs later
    private static final MethodMatcher LOGGER_METHOD = new MethodMatcher("*..Log* *(.., Object[])");

    @Getter
    final String displayName = "Unpack Logger method `new Object[] {...}` into varargs";

    @Getter
    final String description = "For Logger methods that support varargs, convert any final explicit `Object[]` arguments into their unpacked values.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(2);

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(LOGGER_METHOD), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                if (LOGGER_METHOD.matches(mi)) {
                    return mi.withArguments(ListUtils.flatMap(mi.getArguments(), (index, lastArg) -> {
                        // Check if the last argument is a new Object[] array
                        if (index == mi.getArguments().size() - 1 && lastArg instanceof J.NewArray) {
                            // Verify it's an Object[] array
                            J.NewArray arrayArg = (J.NewArray) lastArg;
                            if (arrayArg.getType() instanceof JavaType.Array &&
                                    TypeUtils.isObject(((JavaType.Array) arrayArg.getType()).getElemType())) {
                                // Only make changes if the method has a varargs parameter
                                if (mi.getMethodType() == null || mi.getMethodType().hasFlags(Flag.Varargs)) {
                                    List<Expression> arrayElements = arrayArg.getInitializer();
                                    if (arrayElements == null && !isEmptyArray(arrayArg)) {
                                        return lastArg; // `new Object[2]` holds two nulls
                                    }
                                    if (arrayElements == null || arrayElements.isEmpty() || arrayElements.get(0) instanceof J.Empty) {
                                        return null; // Remove empty array argument
                                    }
                                    if (arrayElements.size() == 1 &&
                                        (wouldBecomeTheArray(arrayElements.get(0)) ||
                                         wouldBecomeTheThrowable(arrayElements.get(0), mi.getMethodType()))) {
                                        return lastArg;
                                    }
                                    return ListUtils.mapFirst(arrayElements, first -> first.withPrefix(lastArg.getPrefix()));
                                }
                            }
                        }
                        return lastArg;
                    }));
                }
                return mi;
            }

            private boolean isEmptyArray(J.NewArray array) {
                if (array.getDimensions().isEmpty()) {
                    return true;
                }
                Expression size = array.getDimensions().get(0).getIndex();
                return size instanceof J.Empty || J.Literal.isLiteralValue(size, 0);
            }

            private boolean returnsTypeVariable(JavaType.@Nullable Method call) {
                if (call == null || !TypeUtils.isObject(call.getReturnType())) {
                    return false;
                }
                // The type of a call has its type variables filled in, and the declaration still has them
                for (JavaType.Method declared : call.getDeclaringType().getMethods()) {
                    if (declared.getName().equals(call.getName()) &&
                        declared.getParameterTypes().size() == call.getParameterTypes().size() &&
                        declared.getReturnType() instanceof JavaType.GenericTypeVariable) {
                        return true;
                    }
                }
                return false;
            }

            /**
             * Passed on its own, an exception selects `error(String, Throwable)` instead of `error(String, Object...)`.
             * Log4j then no longer replaces a placeholder with the exception. SLF4J logs the same either way, because it takes
             * an exception at the end of the array for the one to log.
             */
            private boolean wouldBecomeTheThrowable(Expression element, JavaType.@Nullable Method method) {
                if (method != null && TypeUtils.isAssignableTo("org.slf4j.Logger", method.getDeclaringType())) {
                    return false;
                }
                JavaType type = element.unwrap().getType();
                return type instanceof JavaType.MultiCatch || TypeUtils.isAssignableTo("java.lang.Throwable", type);
            }

            /**
             * A single array of objects, or a `null`, is passed as the varargs array itself rather than as its only element.
             * So can be a conditional of these. The type of a generic call follows from the method that javac then picks.
             */
            private boolean wouldBecomeTheArray(Expression element) {
                Expression e = element.unwrap();
                if (e instanceof J.Ternary) {
                    return wouldBecomeTheArray(((J.Ternary) e).getTruePart()) ||
                           wouldBecomeTheArray(((J.Ternary) e).getFalsePart());
                }
                if (e instanceof J.MethodInvocation && returnsTypeVariable(((J.MethodInvocation) e).getMethodType())) {
                    return true;
                }
                JavaType type = e.getType();
                return type == JavaType.Primitive.Null ||
                       type instanceof JavaType.Array && !(((JavaType.Array) type).getElemType() instanceof JavaType.Primitive);
            }
        });
    }
}
