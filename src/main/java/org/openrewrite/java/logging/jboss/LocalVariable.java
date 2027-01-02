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
package org.openrewrite.java.logging.jboss;

import org.openrewrite.java.template.Matcher;
import org.openrewrite.java.tree.Expression;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaType;

/**
 * An argument that can be evaluated before the others: reading a local variable or a parameter has no effect, and no other
 * method can change what it reads. A literal `null` doesn't match, because `infov(null, "text", args)` is ambiguous: `null`
 * can be the exception or the text.
 */
public class LocalVariable implements Matcher<Expression> {
    @Override
    public boolean matches(Expression argument) {
        if (argument instanceof J.Identifier) {
            JavaType.Variable variable = ((J.Identifier) argument).getFieldType();
            return variable != null && variable.getOwner() instanceof JavaType.Method;
        }
        return false;
    }
}
