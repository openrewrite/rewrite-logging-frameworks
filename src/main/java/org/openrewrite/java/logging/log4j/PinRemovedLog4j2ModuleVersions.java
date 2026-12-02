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
import org.openrewrite.ExecutionContext;
import org.openrewrite.Recipe;
import org.openrewrite.TreeVisitor;
import org.openrewrite.internal.StringUtils;
import org.openrewrite.maven.MavenIsoVisitor;
import org.openrewrite.maven.tree.ManagedDependency;
import org.openrewrite.maven.tree.ResolvedManagedDependency;
import org.openrewrite.semver.Semver;
import org.openrewrite.xml.AddToTagVisitor;
import org.openrewrite.xml.ChangeTagValueVisitor;
import org.openrewrite.xml.tree.Content;
import org.openrewrite.xml.tree.Xml;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableMap;

@EqualsAndHashCode(callSuper = false)
@Value
public class PinRemovedLog4j2ModuleVersions extends Recipe {

    private static final String LOG4J_GROUP_ID = "org.apache.logging.log4j";

    /**
     * Log4j 2.x modules that stopped being released, each with its last release.
     */
    private static final Map<String, String> LAST_RELEASES;

    static {
        Map<String, String> lastReleases = new LinkedHashMap<>();
        lastReleases.put("log4j-flume-ng", "2.23.1");
        lastReleases.put("log4j-jmx-gui", "2.22.0");
        lastReleases.put("log4j-kubernetes", "2.23.1");
        lastReleases.put("log4j-liquibase", "2.19.0");
        lastReleases.put("log4j-mongodb2", "2.13.3");
        lastReleases.put("log4j-mongodb3", "2.23.1");
        lastReleases.put("log4j-nosql", "2.9.1");
        lastReleases.put("log4j-osgi", "2.20.0");
        LAST_RELEASES = unmodifiableMap(lastReleases);
    }

    private static final List<String> DEPENDENCY_TAG_ORDER = asList(
            "groupId", "artifactId", "version", "type", "classifier", "scope", "systemPath", "exclusions", "optional");

    /**
     * Places an added tag where Maven's documentation orders a dependency's tags, so `version` follows `artifactId`.
     */
    private static final Comparator<Content> DEPENDENCY_TAG_COMPARATOR = Comparator.comparingInt(content -> {
        if (!(content instanceof Xml.Tag)) {
            return -1;
        }
        int index = DEPENDENCY_TAG_ORDER.indexOf(((Xml.Tag) content).getName());
        return index < 0 ? DEPENDENCY_TAG_ORDER.size() : index;
    });

    String displayName = "Pin Log4j 2.x modules that are no longer released";

    String description = "Sets the version of `log4j-flume-ng`, `log4j-jmx-gui`, `log4j-kubernetes`, `log4j-liquibase`, " +
            "`log4j-mongodb2`, `log4j-mongodb3`, `log4j-nosql` and `log4j-osgi` to their last release in Maven poms. " +
            "A version property they share with the rest of Log4j could otherwise not be raised past that release, " +
            "and a newer `log4j-bom` no longer manages their version. Log4j's own build is left alone.";

    @Override
    public TreeVisitor<?, ExecutionContext> getVisitor() {
        return new MavenIsoVisitor<ExecutionContext>() {
            @Override
            public Xml.Document visitDocument(Xml.Document document, ExecutionContext ctx) {
                // Log4j's own build declares these modules at its own version, not at a release of them
                if (LOG4J_GROUP_ID.equals(getResolutionResult().getPom().getGroupId())) {
                    return document;
                }
                return super.visitDocument(document, ctx);
            }

            @Override
            public Xml.Tag visitTag(Xml.Tag tag, ExecutionContext ctx) {
                Xml.Tag t = super.visitTag(tag, ctx);
                String artifactId = removedModule(t);
                if (artifactId == null) {
                    return t;
                }
                String lastRelease = LAST_RELEASES.get(artifactId);
                Optional<Xml.Tag> version = t.getChild("version");
                if (version.isPresent()) {
                    String requested = version.get().getValue().orElse(null);
                    if (!lastRelease.equals(requested) && !isLog4j3OrLater(getResolutionResult().getPom().getValue(requested))) {
                        t = (Xml.Tag) new ChangeTagValueVisitor<>(version.get(), lastRelease).visitNonNull(t, ctx, getCursor().getParentOrThrow());
                        maybeUpdateModel();
                    }
                } else if (isDependencyTag() && isManagedByLog4jBom(artifactId)) {
                    t = (Xml.Tag) new AddToTagVisitor<>(t, Xml.Tag.build("<version>" + lastRelease + "</version>"),
                            DEPENDENCY_TAG_COMPARATOR).visitNonNull(t, ctx, getCursor().getParentOrThrow());
                    maybeUpdateModel();
                }
                return t;
            }

            private @Nullable String removedModule(Xml.Tag tag) {
                if (!isDependencyTag() && !isManagedDependencyTag()) {
                    return null;
                }
                String artifactId = tag.getChildValue("artifactId").map(getResolutionResult().getPom()::getValue).orElse(null);
                if (artifactId == null || !LAST_RELEASES.containsKey(artifactId)) {
                    return null;
                }
                return isDependencyTag(LOG4J_GROUP_ID, artifactId) || isManagedDependencyTag(LOG4J_GROUP_ID, artifactId) ? artifactId : null;
            }

            /**
             * Log4j 3.x still releases some of these modules, so a version past 2.x is left as it is.
             */
            private boolean isLog4j3OrLater(@Nullable String version) {
                if (version == null) {
                    return false;
                }
                String major = Semver.majorVersion(version);
                return StringUtils.isNumeric(major) && Integer.parseInt(major) >= 3;
            }

            private boolean isManagedByLog4jBom(String artifactId) {
                ResolvedManagedDependency managed = findManagedDependency(LOG4J_GROUP_ID, artifactId);
                if (managed == null) {
                    return false;
                }
                ManagedDependency bom = managed.getRequestedBom();
                return bom != null &&
                       !isLog4j3OrLater(managed.getVersion()) &&
                       LOG4J_GROUP_ID.equals(bom.getGroupId()) &&
                       "log4j-bom".equals(bom.getArtifactId());
            }
        };
    }
}
