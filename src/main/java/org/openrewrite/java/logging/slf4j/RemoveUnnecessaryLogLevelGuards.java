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
package org.openrewrite.java.logging.slf4j;

import lombok.Getter;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.SemanticallyEqual;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.*;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

public class RemoveUnnecessaryLogLevelGuards extends Recipe {

    private static final Set<String> LOGGER_METHODS = new HashSet<>(Arrays.asList("trace", "debug", "info", "warn", "error"));
    private static final MethodMatcher IS_X_ENABLED = new MethodMatcher("org.slf4j.Logger is*Enabled(..)");
    private static final MethodMatcher GET_MESSAGE_MATCHER = new MethodMatcher("java.lang.Throwable getMessage()");

    @Getter
    final String displayName = "Remove unnecessary log level guards";

    @Getter
    final String description = "Remove `if` statement guards around SLF4J logging calls when parameterized logging makes them unnecessary.";

    @Getter
    final Set<String> tags = new HashSet<>(Arrays.asList("logging", "slf4j"));

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesMethod<>(IS_X_ENABLED), new JavaIsoVisitor<ExecutionContext>() {

            @Override
            public J.Block visitBlock(J.Block block, ExecutionContext ctx) {
                J.Block visited = super.visitBlock(block, ctx);
                return visited.withStatements(ListUtils.flatMap(visited.getStatements(), stmt -> {
                    if (stmt instanceof J.If && shouldRemoveGuard((J.If) stmt)) {
                        J.If ifStmt = (J.If) stmt;
                        String ifStatementWhitespace = ifStmt.getPrefix().getLastWhitespace();
                        String whitespace = ifStatementWhitespace.substring(Math.max(0, ifStatementWhitespace.lastIndexOf('\n')));
                        List<Statement> bodyStatements = ListUtils.map(extractStatements(ifStmt.getThenPart()), st -> st.withPrefix(unindent(st.getPrefix(), whitespace)));
                        return ListUtils.mapFirst(bodyStatements, first -> first.withPrefix(ifStmt.getPrefix()
                                .withComments(ListUtils.concatAll(ifStmt.getPrefix().getComments(), first.getPrefix().getComments()))));
                    }
                    return stmt;

                }));
            }

            /**
             * Puts the lines of a prefix at the indentation of the guard, and keeps its comments.
             */
            private Space unindent(Space prefix, String whitespace) {
                if (prefix.getComments().isEmpty()) {
                    return Space.build(whitespace, emptyList());
                }
                // A line comment needs the line break after it, even where the guard does not start on a line of its own
                UnaryOperator<String> indent = old -> old.contains("\n") && whitespace.contains("\n") ? whitespace : old;
                return prefix.withWhitespace(indent.apply(prefix.getWhitespace()))
                        .withComments(ListUtils.map(prefix.getComments(), comment -> comment.withSuffix(indent.apply(comment.getSuffix()))));
            }

            private boolean hasCommentAfterStatements(Statement thenPart) {
                return thenPart instanceof J.Block && !((J.Block) thenPart).getEnd().getComments().isEmpty();
            }

            private boolean shouldRemoveGuard(J.If ifStatement) {
                if (ifStatement.getElsePart() == null && !hasCommentAfterStatements(ifStatement.getThenPart()) &&
                    IS_X_ENABLED.matches(ifStatement.getIfCondition().getTree())) {
                    J.MethodInvocation guard = (J.MethodInvocation) ifStatement.getIfCondition().getTree();
                    List<Statement> statements = extractStatements(ifStatement.getThenPart());
                    for (Statement stmt : statements) {
                        if (!(stmt instanceof J.MethodInvocation) ||
                                !isValidLoggingCall((J.MethodInvocation) stmt) ||
                                !isGuardedBy((J.MethodInvocation) stmt, guard)) {
                            return false;
                        }
                    }
                    return true;
                }
                return false;
            }

            private List<Statement> extractStatements(Statement thenPart) {
                return thenPart instanceof J.Block ? ((J.Block) thenPart).getStatements() : singletonList(thenPart);
            }

            private boolean isValidLoggingCall(J.MethodInvocation logCall) {
                if (!LOGGER_METHODS.contains(logCall.getSimpleName()) ||
                        logCall.getSelect() == null ||
                        !TypeUtils.isOfClassType(logCall.getSelect().getType(), "org.slf4j.Logger")) {
                    return false;
                }
                return logCall.getArguments().stream().allMatch(this::isArgumentSafe);
            }

            private boolean isGuardedBy(J.MethodInvocation logCall, J.MethodInvocation guard) {
                String guardName = guard.getSimpleName();
                String guardLevel = guardName.substring(2, guardName.length() - "Enabled".length());
                if (!guardLevel.equalsIgnoreCase(logCall.getSimpleName()) ||
                        guard.getSelect() == null ||
                        !SemanticallyEqual.areEqual(guard.getSelect(), logCall.getSelect())) {
                    return false;
                }
                List<Expression> guardArguments = guard.getArguments();
                if (guardArguments.isEmpty() || guardArguments.get(0) instanceof J.Empty) {
                    return true;
                }
                return !logCall.getArguments().isEmpty() &&
                        SemanticallyEqual.areEqual(guardArguments.get(0), logCall.getArguments().get(0));
            }

            private boolean isArgumentSafe(Expression argument) {
                if (argument instanceof J.Literal || argument instanceof J.Identifier) {
                    return true;
                }
                if (argument instanceof J.FieldAccess) {
                    return isFieldAccessSafe((J.FieldAccess) argument);
                }

                if (argument instanceof J.Parentheses) {
                    J.Parentheses<?> parens = (J.Parentheses<?>) argument;
                    if (parens.getTree() instanceof Expression) {
                        return isArgumentSafe((Expression) parens.getTree());
                    }
                    return false;
                }

                if (GET_MESSAGE_MATCHER.matches(argument)) {
                    Expression select = ((J.MethodInvocation) argument).getSelect();
                    return select == null || isArgumentSafe(select);
                }
                return false;
            }

            /**
             * Reading a field of another object fails when that object is `null`, which the guard hides while the level is off.
             */
            private boolean isFieldAccessSafe(J.FieldAccess fieldAccess) {
                if ("class".equals(fieldAccess.getSimpleName()) || "this".equals(fieldAccess.getSimpleName())) {
                    return true;
                }
                Expression target = fieldAccess.getTarget();
                if (!(target instanceof J.Identifier || target instanceof J.FieldAccess)) {
                    return false;
                }
                JavaType.Variable field = fieldAccess.getName().getFieldType();
                if (field != null && field.hasFlags(Flag.Static)) {
                    return true;
                }
                String targetName = target instanceof J.Identifier ?
                        ((J.Identifier) target).getSimpleName() : ((J.FieldAccess) target).getSimpleName();
                return "this".equals(targetName) || "super".equals(targetName);
            }
        });
    }
}
