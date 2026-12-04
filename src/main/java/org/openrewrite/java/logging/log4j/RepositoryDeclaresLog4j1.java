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
import org.jspecify.annotations.Nullable;
import org.openrewrite.*;
import org.openrewrite.gradle.marker.GradleDependencyConfiguration;
import org.openrewrite.gradle.marker.GradleProject;
import org.openrewrite.marker.SearchResult;
import org.openrewrite.maven.tree.Dependency;
import org.openrewrite.maven.tree.MavenResolutionResult;

import java.util.Collection;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A repository-wide precondition: a module that gets Log4j 1.x through another module of the same repository, or
 * through its parent pom, is migrated along with the module that declares it. Transitive dependencies on Log4j 1.x,
 * such as through ZooKeeper 3.4, don't count, so a project already on Log4j 2.x is left alone.
 */
@EqualsAndHashCode(callSuper = false)
@Value
public class RepositoryDeclaresLog4j1 extends ScanningRecipe<AtomicBoolean> {

    String displayName = "Find repositories that declare a Log4j 1.x dependency";

    String description = "Marks every file of a repository in which a Maven or Gradle module declares `log4j:log4j`, " +
                         "`ch.qos.reload4j:reload4j`, `org.slf4j:slf4j-log4j12` or `org.slf4j:slf4j-reload4j` as a direct " +
                         "dependency, including through a parent pom. Dependencies that only come in transitively don't count.";

    @Override
    public AtomicBoolean getInitialValue(ExecutionContext ctx) {
        return new AtomicBoolean();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(AtomicBoolean declared) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile && !declared.get()) {
                    tree.getMarkers().findFirst(MavenResolutionResult.class).ifPresent(mrr -> {
                        if (anyLog4j1(mrr.getPom().getRequestedDependencies())) {
                            declared.set(true);
                        }
                    });
                    tree.getMarkers().findFirst(GradleProject.class).ifPresent(gp -> {
                        for (GradleDependencyConfiguration configuration : gp.getConfigurations()) {
                            if (anyLog4j1(configuration.getRequested())) {
                                declared.set(true);
                                return;
                            }
                        }
                    });
                }
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(AtomicBoolean declared) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile && declared.get()) {
                    return SearchResult.found(tree, "Repository declares a Log4j 1.x dependency");
                }
                return tree;
            }
        };
    }

    private static boolean anyLog4j1(Collection<Dependency> dependencies) {
        for (Dependency dependency : dependencies) {
            if (isLog4j1(dependency.getGroupId(), dependency.getArtifactId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLog4j1(@Nullable String groupId, String artifactId) {
        if (groupId == null) {
            return false;
        }
        switch (groupId) {
            case "log4j":
                return "log4j".equals(artifactId);
            case "ch.qos.reload4j":
                return "reload4j".equals(artifactId);
            case "org.slf4j":
                return "slf4j-log4j12".equals(artifactId) || "slf4j-reload4j".equals(artifactId);
            default:
                return false;
        }
    }
}
