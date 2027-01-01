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
package org.openrewrite.java.logging;

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.JavaTemplate;
import org.openrewrite.java.MethodMatcher;
import org.openrewrite.java.search.UsesMethod;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.staticanalysis.groovy.GroovyFileChecker;
import org.openrewrite.staticanalysis.kotlin.KotlinFileChecker;

import java.util.*;

@EqualsAndHashCode(callSuper = false)
@Value
public class ParameterizedLogging extends Recipe {
    private static final MethodMatcher TO_STRING = new MethodMatcher("*..* toString()");

    @Option(displayName = "Method pattern",
            description = "A method used to find matching statements to parameterize.",
            example = "org.slf4j.Logger info(..)")
    String methodPattern;

    @Option(displayName = "Remove `Object#toString()` invocations from logging parameters",
            description = "Optionally remove `toString(`) method invocations from Object parameters.",
            required = false
    )
    @Nullable
    Boolean removeToString;

    String displayName = "Parameterize logging statements";

    String description = "Transform logging statements using concatenation for messages and variables into a parameterized format. " +
            "For example, `logger.info(\"hi \" + userName)` becomes `logger.info(\"hi {}\", userName)`. This can " +
            "significantly boost performance for messages that otherwise would be assembled with String concatenation. " +
            "Particularly impactful when the log level is not enabled, as no work is done to assemble the message.";

    Set<String> tags = new HashSet<>(Arrays.asList("RSPEC-S2629", "RSPEC-S3457"));

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        TreeVisitor<?, ExecutionContext> preconditions = Preconditions.and(
                new UsesMethod<>(methodPattern, true),
                Preconditions.not(new KotlinFileChecker<>()),
                Preconditions.not(new GroovyFileChecker<>()));
        return Preconditions.check(preconditions, new JavaIsoVisitor<ExecutionContext>() {
            private final MethodMatcher matcher = new MethodMatcher(methodPattern, true);

            @Override
            public J.MethodInvocation visitMethodInvocation(J.MethodInvocation method, ExecutionContext ctx) {
                J.MethodInvocation m = super.visitMethodInvocation(method, ctx);
                if (matcher.matches(m) && !m.getArguments().isEmpty() && !(m.getArguments().get(0) instanceof J.Empty)) {
                    final int logMsgIndex = isMarker(m.getArguments().get(0)) ? 1 : 0;
                    // Only process if we have at most 2 arguments after accounting for marker
                    if (m.getArguments().size() - logMsgIndex > 2) {
                        return m;
                    }
                    Expression logMsg = m.getArguments().get(logMsgIndex);
                    if (isStringConcatenation(logMsg)) {
                        StringBuilder messageBuilder = new StringBuilder();
                        List<Expression> newArgList = new ArrayList<>();
                        List<Expression> concatenationArgs = new ArrayList<>();
                        List<Expression> regularArgs = new ArrayList<>();
                        Expression possibleThrowable = null;

                        // First, process all arguments
                        for (int index = 0; index < m.getArguments().size(); index++) {
                            Expression arg = m.getArguments().get(index);
                            if (index == logMsgIndex) {
                                MessageAndArguments literalAndArgs = concatenationToLiteral(arg, new MessageAndArguments("", new ArrayList<>()));
                                concatenationArgs.addAll(literalAndArgs.arguments);
                            } else if (index == m.getArguments().size() - 1 &&
                                    TypeUtils.isAssignableTo("java.lang.Throwable", arg.getType())) {
                                possibleThrowable = arg;
                            } else {
                                regularArgs.add(arg);
                            }
                        }

                        // Nothing to parameterize when the message is just concatenated string literals;
                        // skip to preserve the original formatting (e.g. line breaks between literals).
                        if (concatenationArgs.isEmpty()) {
                            return m;
                        }

                        // Check if any of the concatenation arguments is a throwable
                        // If so, skip parameterization to preserve exception handling behavior
                        boolean hasThrowableInConcatenation = concatenationArgs.stream()
                                .anyMatch(arg -> TypeUtils.isAssignableTo("java.lang.Throwable", arg.getType()));

                        if (hasThrowableInConcatenation) {
                            return m; // Skip parameterization when throwables are concatenated
                        }

                        int otherArguments = regularArgs.size() - logMsgIndex;
                        if (!placeholdersKeepTheirArguments(logMsg, otherArguments) ||
                                otherArguments == 0 && possibleThrowable == null &&
                                concatenationArgs.size() == 1 && isObjectArray(concatenationArgs.get(0))) {
                            return m;
                        }

                        // Build the message template
                        for (int index = 0; index < m.getArguments().size(); index++) {
                            if (index > 0) {
                                messageBuilder.append(", ");
                            }
                            if (index == logMsgIndex) {
                                messageBuilder.append("\"");
                                MessageAndArguments literalAndArgs = concatenationToLiteral(m.getArguments().get(index), new MessageAndArguments("", new ArrayList<>()));
                                messageBuilder.append(literalAndArgs.message);
                                messageBuilder.append("\"");
                                literalAndArgs.arguments.forEach(arg -> messageBuilder.append(", #{any()}"));
                            } else {
                                messageBuilder.append("#{any()}");
                            }
                        }

                        // Assemble arguments in correct order: regular args, concatenation args, throwable (if any)
                        newArgList.addAll(regularArgs);
                        newArgList.addAll(concatenationArgs);
                        if (possibleThrowable != null) {
                            newArgList.add(possibleThrowable);
                        }

                        m = JavaTemplate.apply(escapeDollarSign(messageBuilder.toString()), new Cursor(getCursor().getParent(), m), m.getCoordinates().replaceArguments(), newArgList.toArray());
                    } else if (isSlf4j(m) && TypeUtils.isAssignableTo("java.lang.Throwable", logMsg.getType())) {
                        // SLF4J has no method that takes an exception as the message, and after "{}" it takes one as the
                        // cause, which leaves the `{}` in the text
                        m = JavaTemplate.builder((logMsgIndex == 1 ? "#{any()}, " : "") + "String.valueOf(#{any(java.lang.Object)})" +
                                        (m.getArguments().size() - logMsgIndex == 2 ? ", #{any()}" : ""))
                                .contextSensitive()
                                .build()
                                .apply(new Cursor(getCursor().getParent(), m), m.getCoordinates().replaceArguments(), m.getArguments().toArray());
                    } else if (logMsg instanceof J.Identifier && TypeUtils.isAssignableTo("java.lang.Throwable", logMsg.getType())) {
                        return m;
                    } else if (isNonStringMessage(logMsg.getType())) {
                        StringBuilder messageBuilder = new StringBuilder();
                        if (logMsgIndex == 1) {
                            messageBuilder.append("#{any()}, ");
                        }
                        messageBuilder.append("\"{}\"");
                        for (int i = logMsgIndex; i < m.getArguments().size(); i++) {
                            messageBuilder.append(", #{any()}");
                        }
                        m = JavaTemplate.builder(escapeDollarSign(messageBuilder.toString()))
                                .contextSensitive()
                                .build()
                                .apply(new Cursor(getCursor().getParent(), m), m.getCoordinates().replaceArguments(), m.getArguments().toArray());
                    }
                    if (Boolean.TRUE.equals(removeToString)) {
                        m = m.withArguments(ListUtils.map(m.getArguments(), (index, arg) -> index > logMsgIndex ? removeToString(arg) : arg));
                    }
                }

                // Avoid changing reference if the templating didn't actually change the contents of the method
                if (m != method && m.print(getCursor().getParentTreeCursor()).equals(method.print(getCursor().getParentTreeCursor()))) {
                    return method;
                }
                return m;
            }

            private boolean isSlf4j(J.MethodInvocation m) {
                return m.getMethodType() != null &&
                        TypeUtils.isAssignableTo("org.slf4j.Logger", m.getMethodType().getDeclaringType());
            }

            private boolean isMarker(Expression expression) {
                JavaType expressionType = expression.getType();
                return TypeUtils.isAssignableTo("org.slf4j.Marker", expressionType) ||
                        TypeUtils.isAssignableTo("org.apache.logging.log4j.Marker", expressionType) ||
                        TypeUtils.isAssignableTo("java.lang.System.Logger.Level", expressionType) ||
                        TypeUtils.isAssignableTo("java.util.logging.Level", expressionType);
            }
        });
    }

    private static Expression removeToString(Expression arg) {
        if (arg instanceof J.MethodInvocation && TO_STRING.matches((J.MethodInvocation) arg)) {
            Expression select = ((J.MethodInvocation) arg).getSelect();
            if (select != null && !TypeUtils.isAssignableTo("java.lang.Throwable", select.getType()) &&
                !(select.getType() instanceof JavaType.Array)) {
                return select.withPrefix(arg.getPrefix());
            }
        }
        return arg;
    }

    private static boolean isStringConcatenation(Expression expression) {
        return expression instanceof J.Binary &&
                ((J.Binary) expression).getOperator() == J.Binary.Type.Addition &&
                TypeUtils.isString(expression.getType());
    }

    /**
     * An array that a varargs parameter takes as all of its arguments, rather than as one of them.
     */
    private static boolean isObjectArray(Expression expression) {
        return expression.getType() instanceof JavaType.Array &&
               !(((JavaType.Array) expression.getType()).getElemType() instanceof JavaType.Primitive);
    }

    /**
     * Whether each {@code {}} already in the message still takes the argument it took before. The concatenated values
     * are passed after the other arguments, so all of those need their placeholders ahead of the first concatenated value.
     * A backslash in front of a new {@code {}} would escape it.
     */
    private static boolean placeholdersKeepTheirArguments(Expression message, int otherArguments) {
        List<Expression> operands = new ArrayList<>();
        addOperands(message, operands);
        int placeholders = 0;
        boolean afterValue = false;
        StringBuilder text = new StringBuilder();
        for (Expression operand : operands) {
            if (operand instanceof J.Literal) {
                text.append(((J.Literal) operand).getValue());
                continue;
            }
            int found = countPlaceholders(text);
            if (text.toString().endsWith("\\") || afterValue && found > 0) {
                return false;
            }
            placeholders += found;
            afterValue = true;
            text.setLength(0);
        }
        return placeholders == otherArguments && countPlaceholders(text) == 0;
    }

    private static void addOperands(Expression expression, List<Expression> operands) {
        if (expression instanceof J.Binary && isStringConcatenation(expression)) {
            addOperands(((J.Binary) expression).getLeft(), operands);
            addOperands(((J.Binary) expression).getRight(), operands);
        } else {
            operands.add(expression);
        }
    }

    private static int countPlaceholders(CharSequence text) {
        int count = 0;
        for (int i = text.toString().indexOf("{}"); i >= 0; i = text.toString().indexOf("{}", i + 2)) {
            count++;
        }
        return count;
    }

    /**
     * A message of a known type other than {@code String}, which SLF4J takes only as the argument of {@code "{}"}.
     */
    private static boolean isNonStringMessage(@Nullable JavaType type) {
        return type != null && !(type instanceof JavaType.Unknown) &&
               type != JavaType.Primitive.Null && type != JavaType.Primitive.None &&
               !TypeUtils.isString(type) &&
               !TypeUtils.isAssignableTo("java.util.function.Supplier", type);
    }

    private static final class MessageAndArguments {
        private final List<Expression> arguments;
        private String message;

        boolean previousMessageWasStringLiteral;

        private MessageAndArguments(String message, List<Expression> arguments) {
            this.message = message;
            this.arguments = arguments;
        }
    }

    private static MessageAndArguments concatenationToLiteral(Expression message, MessageAndArguments result) {
        if (!(message instanceof J.Binary)) {
            result.arguments.add(message);
            return result;
        }

        J.Binary concat = (J.Binary) message;
        if (isStringConcatenation(concat.getLeft())) {
            concatenationToLiteral(concat.getLeft(), result);
        } else if (concat.getLeft() instanceof J.Literal) {
            J.Literal left = (J.Literal) concat.getLeft();
            result.message = getLiteralValue(left) + result.message;
            result.previousMessageWasStringLiteral = left.getType() == JavaType.Primitive.String;
        } else {
            result.message = "{}" + result.message;
            result.arguments.add(concat.getLeft());
            result.previousMessageWasStringLiteral = false;
        }

        if (isStringConcatenation(concat.getRight())) {
            concatenationToLiteral(concat.getRight(), result);
        } else if (concat.getRight() instanceof J.Literal) {
            J.Literal right = (J.Literal) concat.getRight();
            boolean rightIsStringLiteral = right.getType() == JavaType.Primitive.String;
            if (result.previousMessageWasStringLiteral && rightIsStringLiteral) {
                result.message += "\" +" + right.getPrefix().getWhitespace() + "\"" + getLiteralValue(right);
            } else {
                result.message += getLiteralValue(right);
            }
            result.previousMessageWasStringLiteral = rightIsStringLiteral;
        } else {
            // prevent inadvertently appending {} to # to create #{}, which creates an additional JavaTemplate argument
            if (result.message.endsWith("#")) {
                result.message += "\\";
            }
            result.message += "{}";
            result.arguments.add(concat.getRight());
            result.previousMessageWasStringLiteral = false;
        }

        return result;
    }

    private static @Nullable Object getLiteralValue(J.Literal literal) {
        String valueSource = literal.getValueSource();
        if (valueSource == null ||
                (literal.getType() != JavaType.Primitive.String && literal.getType() != JavaType.Primitive.Char)) {
            return literal.getValue();
        }
        String content = valueSource.substring(1, valueSource.length() - 1);
        if (literal.getType() == JavaType.Primitive.Char && "\"".equals(content)) {
            content = "\\\"";
        }
        return content.replace("\\", "\\\\");
    }

    private static String escapeDollarSign(String value) {
        return value.replaceAll("\\$", "\\\\\\$");
    }
}
