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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.internal.ListUtils;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.Flag;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;
import org.openrewrite.java.tree.Space;
import org.openrewrite.java.tree.Statement;
import org.openrewrite.java.tree.TypeUtils;
import org.openrewrite.marker.Markers;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static java.util.Collections.emptyList;
import static java.util.stream.Collectors.toSet;
import static org.openrewrite.java.tree.J.Modifier.Type.Abstract;

@EqualsAndHashCode(callSuper = false)
@Value
public class ChangeLoggersToPrivate extends ScanningRecipe<Set<String>> {

    private static final Set<String> LOGGER_TYPES = Arrays.stream(LoggingFramework.values())
            .map(LoggingFramework::getLoggerType)
            .collect(toSet());

    String displayName = "Change logger fields to `private`";

    String description = "Ensures that logger fields are declared as `private` to encapsulate logging mechanics within the class.";

    @Override
    public Set<String> getInitialValue(ExecutionContext ctx) {
        return new HashSet<>();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Set<String> referencedFromOtherClasses) {
        return Preconditions.check(usesAnyLogger(), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Identifier visitIdentifier(J.Identifier identifier, ExecutionContext ctx) {
                JavaType.Variable fieldType = identifier.getFieldType();
                if (fieldType != null && isLoggerType(fieldType.getType())) {
                    JavaType.FullyQualified owner = TypeUtils.asFullyQualified(fieldType.getOwner());
                    if (owner != null && (!topLevelName(owner).equals(enclosingTopLevelName()) ||
                                          !isFoundWhenPrivate(identifier, fieldType, owner))) {
                        referencedFromOtherClasses.add(fieldKey(owner, fieldType.getName()));
                    }
                }
                return super.visitIdentifier(identifier, ctx);
            }

            /**
             * A private field is not inherited. Within the same top level class, a reference finds it only through its own
             * class: by a target of exactly that type, or from inside that class. A nested class that inherits the field
             * would not compile, or would find another field of the same name.
             */
            private boolean isFoundWhenPrivate(J.Identifier identifier, JavaType.Variable field, JavaType.FullyQualified owner) {
                Object parent = getCursor().getParentTreeCursor().getValue();
                if (parent instanceof J.FieldAccess && ((J.FieldAccess) parent).getName().isScope(identifier)) {
                    return TypeUtils.isOfClassType(((J.FieldAccess) parent).getTarget().getType(), owner.getFullyQualifiedName());
                }
                boolean inherited = false;
                Object inner = null;
                for (Cursor c = getCursor(); c != null; c = c.getParent()) {
                    Object value = c.getValue();
                    if (!(value instanceof J)) {
                        continue;
                    }
                    JavaType.FullyQualified type = null;
                    if (value instanceof J.ClassDeclaration) {
                        type = ((J.ClassDeclaration) value).getType();
                    } else if (value instanceof J.NewClass && inner != null && inner == ((J.NewClass) value).getBody()) {
                        // The body of an anonymous class, or of an enum constant, is a subclass
                        if (TypeUtils.isAssignableTo(owner.getFullyQualifiedName(), ((J.NewClass) value).getType())) {
                            inherited = true;
                        }
                    }
                    inner = value;
                    if (type == null) {
                        continue;
                    }
                    if (TypeUtils.isOfClassType(type, owner.getFullyQualifiedName())) {
                        // From a subclass inside it, only a static field is the same one
                        return !inherited || field.hasFlags(Flag.Static);
                    }
                    if (inherited && declaresOrInherits(type, field.getName())) {
                        return false;
                    }
                    if (TypeUtils.isAssignableTo(owner.getFullyQualifiedName(), type)) {
                        inherited = true;
                    }
                }
                return false;
            }

            private boolean declaresOrInherits(JavaType.FullyQualified type, String name) {
                for (JavaType.FullyQualified t = type; t != null; t = t.getSupertype()) {
                    for (JavaType.Variable member : t.getMembers()) {
                        if (name.equals(member.getName())) {
                            return true;
                        }
                    }
                }
                return false;
            }

            private String enclosingTopLevelName() {
                J.ClassDeclaration topLevel = null;
                for (Cursor c = getCursor(); c != null; c = c.getParent()) {
                    if (c.getValue() instanceof J.ClassDeclaration) {
                        topLevel = c.getValue();
                    }
                }
                return topLevel == null || topLevel.getType() == null ? "" : topLevel.getType().getFullyQualifiedName();
            }
        });
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Set<String> referencedFromOtherClasses) {
        return Preconditions.check(usesAnyLogger(), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.VariableDeclarations visitVariableDeclarations(J.VariableDeclarations multiVariable, ExecutionContext ctx) {
                J.VariableDeclarations mv = super.visitVariableDeclarations(multiVariable, ctx);
                if (mv.getTypeExpression() == null ||
                        !isLoggerType(mv.getTypeExpression().getType()) ||
                        mv.hasModifier(J.Modifier.Type.Private) ||
                        isOpenOrOverrides(mv) ||
                        isReferencedFromOtherClasses(mv, referencedFromOtherClasses)) {
                    return mv;
                }

                Cursor parent = getCursor().getParentTreeCursor();
                if (!(parent.getValue() instanceof J.Block)) {
                    return mv;
                }

                parent = parent.getParentTreeCursor();
                if (!(parent.getValue() instanceof J.ClassDeclaration)) {
                    return mv;
                }

                J.ClassDeclaration classDeclaration = parent.getValue();
                if (classDeclaration.getKind() == J.ClassDeclaration.Kind.Type.Interface ||
                        classDeclaration.getKind() == J.ClassDeclaration.Kind.Type.Annotation ||
                        classDeclaration.hasModifier(Abstract)) {
                    return mv;
                }

                if (changesSerialVersionUid(classDeclaration)) {
                    return mv;
                }

                List<J.Modifier> mapped = ListUtils.map(mv.getModifiers(), mod -> {
                    if (mod.getType() == J.Modifier.Type.Public ||
                            mod.getType() == J.Modifier.Type.Protected ||
                            mod.getType() == J.Modifier.Type.Private) {
                        return mod.withType(J.Modifier.Type.Private);
                    }
                    return mod;
                });
                if (mapped == mv.getModifiers()) {
                    mapped = ListUtils.insert(mapped, new J.Modifier(
                            Tree.randomId(),
                            Space.EMPTY,
                            Markers.EMPTY,
                            null,
                            J.Modifier.Type.Private,
                            emptyList()
                    ), 0);
                }
                return maybeAutoFormat(mv, mv.withModifiers(mapped), mv.getTypeExpression(), ctx, getCursor().getParentTreeCursor());
            }
        });
    }

    /**
     * Java computes the version of a serializable class that declares none from its fields and their modifiers.
     * An object written before the change could then no longer be read.
     */
    private static boolean changesSerialVersionUid(J.ClassDeclaration classDeclaration) {
        if (classDeclaration.getKind() != J.ClassDeclaration.Kind.Type.Class ||
                !TypeUtils.isAssignableTo("java.io.Serializable", classDeclaration.getType())) {
            return false;
        }
        for (Statement statement : classDeclaration.getBody().getStatements()) {
            if (statement instanceof J.VariableDeclarations) {
                J.VariableDeclarations field = (J.VariableDeclarations) statement;
                if (field.hasModifier(J.Modifier.Type.Static) && field.hasModifier(J.Modifier.Type.Final) &&
                        field.getVariables().stream().anyMatch(v -> "serialVersionUID".equals(v.getSimpleName()))) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Kotlin allows neither modifier on a private property.
     */
    private static boolean isOpenOrOverrides(J.VariableDeclarations mv) {
        for (J.Modifier modifier : mv.getModifiers()) {
            if ("open".equals(modifier.getKeyword()) || "override".equals(modifier.getKeyword())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isReferencedFromOtherClasses(J.VariableDeclarations mv, Set<String> referencedFromOtherClasses) {
        for (J.VariableDeclarations.NamedVariable variable : mv.getVariables()) {
            JavaType.Variable variableType = variable.getVariableType();
            JavaType.FullyQualified owner = variableType == null ? null : TypeUtils.asFullyQualified(variableType.getOwner());
            if (owner != null && referencedFromOtherClasses.contains(fieldKey(owner, variableType.getName()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLoggerType(@Nullable JavaType type) {
        JavaType.FullyQualified fqnType = TypeUtils.asFullyQualified(type);
        return fqnType != null && LOGGER_TYPES.contains(fqnType.getFullyQualifiedName());
    }

    private static String topLevelName(JavaType.FullyQualified type) {
        JavaType.FullyQualified topLevel = type;
        while (topLevel.getOwningClass() != null) {
            topLevel = topLevel.getOwningClass();
        }
        return topLevel.getFullyQualifiedName();
    }

    private static String fieldKey(JavaType.FullyQualified owner, String name) {
        return owner.getFullyQualifiedName() + "#" + name;
    }

    private static TreeVisitor<?, ExecutionContext> usesAnyLogger() {
        UsesType[] usesTypes = new UsesType[LOGGER_TYPES.size()];
        int i = 0;
        for (String fqn : LOGGER_TYPES) {
            usesTypes[i++] = new UsesType<>(fqn, true);
        }
        return Preconditions.or(usesTypes);
    }
}
