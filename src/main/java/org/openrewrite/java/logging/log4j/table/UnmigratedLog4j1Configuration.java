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
package org.openrewrite.java.logging.log4j.table;

import com.fasterxml.jackson.annotation.JsonIgnoreType;
import lombok.Value;
import org.openrewrite.Column;
import org.openrewrite.DataTable;
import org.openrewrite.Recipe;

@JsonIgnoreType
public class UnmigratedLog4j1Configuration extends DataTable<UnmigratedLog4j1Configuration.Row> {

    public UnmigratedLog4j1Configuration(Recipe recipe) {
        super(recipe,
                "Unmigrated Log4j 1.x configuration",
                "Log4j 1.x configuration settings and configurator calls that have no Log4j 2.x equivalent, " +
                "or that could not be converted safely, and so have to be migrated by hand.");
    }

    @Value
    public static class Row {

        @Column(displayName = "Source path",
                description = "The path of the configuration file or the source file that holds the setting.")
        String sourcePath;

        @Column(displayName = "Setting",
                description = "The Log4j 1.x setting, element or method call that was not converted.")
        String setting;

        @Column(displayName = "Reason",
                description = "Why it was not converted, and what to do by hand.")
        String reason;
    }
}
