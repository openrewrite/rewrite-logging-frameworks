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
package org.openrewrite.java.logging.slf4j;

import lombok.Getter;
import org.openrewrite.Cursor;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavadocVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.*;
import org.openrewrite.marker.Markers;

import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.openrewrite.Tree.randomId;

public class LoggersNamedForEnclosingClass extends Recipe {

    private static final MethodMatcher LOGGERFACTORY_GETLOGGER = new MethodMatcher(
            "org.slf4j.LoggerFactory getLogger(Class)");

    @Getter
    final String displayName = "Loggers should be named for their enclosing classes";

    @Getter
    final String description = "Ensure `LoggerFactory#getLogger(Class)` is called with the enclosing class as argument.";

    @Getter
    final Duration estimatedEffortPerOccurrence = Duration.ofMinutes(1);

    @Getter
    final Set<String> tags = new HashSet<>(Arrays.asList("RSPEC-S3416", "logging", "slf4j"));

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesType<>("org.slf4j.LoggerFactory", null), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            protected JavadocVisitor<ExecutionContext> getJavadocVisitor() {
                return new JavadocVisitor<ExecutionContext>(this) {
                    @Override
                    public Javadoc visitDocComment(Javadoc.DocComment javadoc, ExecutionContext ctx) {
                        return javadoc;
                    }
                };
            }

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation mi = super.visitMethodInvocation(method, ctx);
                if (!LOGGERFACTORY_GETLOGGER.matches(mi)) {
                    return mi;
                }

                J.ClassDeclaration firstEnclosingClass = getCursor().firstEnclosing(J.ClassDeclaration.class);
                if (firstEnclosingClass == null) {
                    return mi;
                }

                J.Block block = getCursor().firstEnclosing(J.Block.class);
                if (block != null && block.isStatic()) {
                    return mi;
                }

                Expression firstArgument = mi.getArguments().get(0);
                if (isThisClass(firstArgument) || isThisGetClass(firstArgument)) {
                    if (firstEnclosingClass.hasModifier(J.Modifier.Type.Final) && !isInAnonymousClass()) {
                        return replaceMethodArgument(mi, firstEnclosingClass);
                    }
                } else if (isClassLiteral(firstArgument) &&
                           !isEnclosingClass(((J.FieldAccess) firstArgument).getTarget(), firstEnclosingClass)) {
                    if (firstArgument.getType() instanceof JavaType.Parameterized) {
                        maybeRemoveImport(((JavaType.Parameterized) firstArgument.getType()).getTypeParameters().get(0).toString());
                    }
                    return replaceMethodArgument(mi, firstEnclosingClass);
                }

                return mi;
            }

            /**
             * There, `getClass()` is the anonymous class and not the class around it.
             */
            private boolean isInAnonymousClass() {
                Cursor body = getCursor().dropParentUntil(it -> it == Cursor.ROOT_VALUE || it instanceof J.ClassDeclaration ||
                        it instanceof J.Block);
                while (body.getValue() instanceof J.Block) {
                    if (body.getParentTreeCursor().getValue() instanceof J.NewClass) {
                        return true;
                    }
                    body = body.dropParentUntil(it -> it == Cursor.ROOT_VALUE || it instanceof J.ClassDeclaration ||
                            it instanceof J.Block);
                }
                return false;
            }

            private boolean isThisGetClass(Expression argument) {
                if (!(argument instanceof J.MethodInvocation)) {
                    return false;
                }
                J.MethodInvocation getClass = (J.MethodInvocation) argument;
                Expression select = getClass.getSelect();
                return "getClass".equals(getClass.getSimpleName()) &&
                       getClass.getArguments().stream().allMatch(J.Empty.class::isInstance) &&
                       (select == null || select instanceof J.Identifier && "this".equals(((J.Identifier) select).getSimpleName()));
            }

            private boolean isClassLiteral(Expression argument) {
                return argument instanceof J.FieldAccess && "class".equals(((J.FieldAccess) argument).getSimpleName());
            }

            private boolean isEnclosingClass(Expression target, J.ClassDeclaration enclosingClass) {
                JavaType.FullyQualified targetType = TypeUtils.asFullyQualified(target.getType());
                if (targetType != null && enclosingClass.getType() != null) {
                    return TypeUtils.isOfClassType(enclosingClass.getType(), targetType.getFullyQualifiedName());
                }
                String targetName = target instanceof J.Identifier ? ((J.Identifier) target).getSimpleName() :
                        target instanceof J.FieldAccess ? ((J.FieldAccess) target).getSimpleName() : null;
                return enclosingClass.getSimpleName().equals(targetName);
            }

            private boolean isThisClass(Expression argument) {
                return argument instanceof J.FieldAccess &&
                       "class".equals(((J.FieldAccess) argument).getSimpleName()) &&
                       ((J.FieldAccess) argument).getTarget() instanceof J.Identifier &&
                       "this".equals(((J.Identifier) ((J.FieldAccess) argument).getTarget()).getSimpleName());
            }

            private J.MethodInvocation replaceMethodArgument(J.MethodInvocation mi, J.ClassDeclaration enclosingClass) {
                JavaType.FullyQualified classType = enclosingClass.getType();
                JavaType classLiteralType = classType == null ? null :
                        new JavaType.Parameterized(null, JavaType.ShallowClass.build("java.lang.Class"), singletonList(classType));
                Expression argument = mi.getArguments().get(0);
                J.FieldAccess classLiteral = new J.FieldAccess(
                        randomId(),
                        argument.getPrefix(),
                        Markers.EMPTY,
                        new J.Identifier(randomId(), Space.EMPTY, Markers.EMPTY, emptyList(), enclosingClass.getSimpleName(), classType, null),
                        JLeftPadded.build(new J.Identifier(randomId(), Space.EMPTY, Markers.EMPTY, emptyList(), "class", classLiteralType, null)),
                        classLiteralType);
                return mi.withArguments(singletonList(classLiteral));
            }
        });
    }
}
