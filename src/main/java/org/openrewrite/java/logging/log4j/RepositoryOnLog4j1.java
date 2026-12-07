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
import org.openrewrite.java.search.UsesType;
import org.openrewrite.java.tree.J;
import org.openrewrite.java.tree.JavaSourceFile;
import org.openrewrite.marker.SearchResult;
import org.openrewrite.maven.tree.Dependency;
import org.openrewrite.maven.tree.MavenResolutionResult;
import org.openrewrite.maven.tree.ResolvedDependency;

import java.util.Collection;

/**
 * A repository-wide precondition: a module that gets Log4j 1.x through another module of the same repository, or
 * through its parent pom, is migrated along with the module that declares it.
 */
@EqualsAndHashCode(callSuper = false)
@Value
public class RepositoryOnLog4j1 extends ScanningRecipe<RepositoryOnLog4j1.Accumulator> {

    String displayName = "Find repositories on Log4j 1.x";

    String description = "Marks every file of a repository in which a Maven or Gradle module declares `log4j:log4j`, " +
                         "`ch.qos.reload4j:reload4j`, `org.slf4j:slf4j-log4j12` or `org.slf4j:slf4j-reload4j` as a direct " +
                         "dependency, including through a parent pom, or in which Java code uses the Log4j 1.x API and " +
                         "a module gets `log4j:log4j` or `ch.qos.reload4j:reload4j` transitively. A transitive Log4j 1.x " +
                         "alone doesn't count, so a project already on Log4j 2.x is left alone, and neither does one " +
                         "alongside `org.slf4j:log4j-over-slf4j`, whose Log4j 1.x API calls go to SLF4J. A repository " +
                         "that declares classes in `org.apache.log4j` itself, such as a Log4j 1.x implementation or " +
                         "bridge, is never marked.";

    public static class Accumulator {
        boolean declared;
        boolean resolved;
        boolean resolvesLog4jOverSlf4j;
        boolean usesLog4j1Api;
        boolean declaresLog4j1Package;

        boolean isOnLog4j1() {
            return !declaresLog4j1Package && (declared || resolved && usesLog4j1Api && !resolvesLog4jOverSlf4j);
        }
    }

    @Override
    public Accumulator getInitialValue(ExecutionContext ctx) {
        return new Accumulator();
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getScanner(Accumulator acc) {
        TreeVisitor<?, ExecutionContext> usesLog4j1Api = new UsesType<>("org.apache.log4j..*", false);
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (!(tree instanceof SourceFile)) {
                    return tree;
                }
                if (tree instanceof JavaSourceFile) {
                    J.Package pkg = ((JavaSourceFile) tree).getPackageDeclaration();
                    if (pkg != null && isLog4j1Package(pkg.getPackageName())) {
                        acc.declaresLog4j1Package = true;
                    } else if (!acc.usesLog4j1Api && usesLog4j1Api.visit(tree, ctx) != tree) {
                        acc.usesLog4j1Api = true;
                    }
                }
                tree.getMarkers().findFirst(MavenResolutionResult.class).ifPresent(mrr -> {
                    acc.declared |= anyDeclared(mrr.getPom().getRequestedDependencies());
                    for (ResolvedDependency dependency : mrr.findDependencies(d -> true, null)) {
                        recordResolved(acc, dependency);
                    }
                });
                tree.getMarkers().findFirst(GradleProject.class).ifPresent(gp -> {
                    for (GradleDependencyConfiguration configuration : gp.getConfigurations()) {
                        acc.declared |= anyDeclared(configuration.getRequested());
                        for (ResolvedDependency dependency : configuration.getResolved()) {
                            recordResolved(acc, dependency);
                        }
                    }
                });
                return tree;
            }
        };
    }

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor(Accumulator acc) {
        return new TreeVisitor<Tree, ExecutionContext>() {
            @Override
            public @Nullable Tree visit(@Nullable Tree tree, ExecutionContext ctx) {
                if (tree instanceof SourceFile && acc.isOnLog4j1()) {
                    return SearchResult.found(tree, "Repository is on Log4j 1.x");
                }
                return tree;
            }
        };
    }

    private static boolean isLog4j1Package(String packageName) {
        return "org.apache.log4j".equals(packageName) || packageName.startsWith("org.apache.log4j.");
    }

    private static void recordResolved(Accumulator acc, ResolvedDependency dependency) {
        String groupId = dependency.getGroupId();
        String artifactId = dependency.getArtifactId();
        if ("log4j".equals(groupId) && "log4j".equals(artifactId) ||
            "ch.qos.reload4j".equals(groupId) && "reload4j".equals(artifactId)) {
            acc.resolved = true;
        } else if ("org.slf4j".equals(groupId) && "log4j-over-slf4j".equals(artifactId)) {
            acc.resolvesLog4jOverSlf4j = true;
        }
    }

    private static boolean anyDeclared(Collection<Dependency> dependencies) {
        for (Dependency dependency : dependencies) {
            if (isDeclaredLog4j1(dependency.getGroupId(), dependency.getArtifactId())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDeclaredLog4j1(@Nullable String groupId, String artifactId) {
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
