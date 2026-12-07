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

import lombok.EqualsAndHashCode;
import lombok.Value;
import org.openrewrite.ExecutionContext;
import org.openrewrite.Preconditions;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.java.JavaIsoVisitor;
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.J;

@EqualsAndHashCode(callSuper = false)
@Value
public class RemoveUnusedLog4j1Imports extends Recipe {

    String displayName = "Remove unused Log4j 1.x imports";

    String description = "Removes the imports of Log4j 1.x types that a file doesn't use. Otherwise moving the Log4j 1.x " +
                         "package to Log4j 2.x's would turn them into imports of types that don't exist there, such as " +
                         "`org.apache.logging.log4j.ConsoleAppender`.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return Preconditions.check(new UsesType<>("org.apache.log4j..*", false), new JavaIsoVisitor<ExecutionContext>() {
            @Override
            public J.Import visitImport(J.Import anImport, ExecutionContext ctx) {
                String packageName = anImport.getPackageName();
                if (!anImport.isStatic() &&
                    ("org.apache.log4j".equals(packageName) || packageName.startsWith("org.apache.log4j."))) {
                    maybeRemoveImport(anImport.getTypeName());
                }
                return anImport;
            }
        });
    }
}
