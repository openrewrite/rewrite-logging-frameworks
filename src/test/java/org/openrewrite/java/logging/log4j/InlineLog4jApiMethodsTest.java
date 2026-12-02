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

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.openrewrite.DocumentExample;
import org.openrewrite.InMemoryExecutionContext;
import org.openrewrite.java.JavaParser;
import org.openrewrite.test.RecipeSpec;
import org.openrewrite.test.RewriteTest;

import static org.openrewrite.java.Assertions.java;

class InlineLog4jApiMethodsTest implements RewriteTest {

    @Override
    public void defaults(RecipeSpec spec) {
        spec.recipeFromResources("org.apache.logging.log4j.InlineLog4jApiMethods")
          .parser(JavaParser.fromJavaVersion().classpathFromResources(new InMemoryExecutionContext(), "log4j-api-2"));
    }

    @DocumentExample
    @Test
    void structuredDataIdConstructorWithIntEnterpriseNumber() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.logging.log4j.message.StructuredDataId;

              class Test {
                  StructuredDataId id(String[] required, String[] optional) {
                      return new StructuredDataId("origin", 32473, required, optional);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.message.StructuredDataId;

              class Test {
                  StructuredDataId id(String[] required, String[] optional) {
                      return new StructuredDataId("origin", String.valueOf(32473), required, optional);
                  }
              }
              """
          )
        );
    }

    @Test
    void structuredDataIdConstructorWithMaxLength() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.logging.log4j.message.StructuredDataId;

              class Test {
                  StructuredDataId id(int enterpriseNumber) {
                      return new StructuredDataId("origin", enterpriseNumber, new String[0], new String[0], 32);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.message.StructuredDataId;

              class Test {
                  StructuredDataId id(int enterpriseNumber) {
                      return new StructuredDataId("origin", String.valueOf(enterpriseNumber), new String[0], new String[0], 32);
                  }
              }
              """
          )
        );
    }

    @Test
    void parameterizedMessageConstructorWithStringArguments() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.logging.log4j.message.ParameterizedMessage;

              class Test {
                  ParameterizedMessage message(String[] args, Throwable t) {
                      return new ParameterizedMessage("{} {}", args, t);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.message.ParameterizedMessage;

              import java.util.Arrays;

              class Test {
                  ParameterizedMessage message(String[] args, Throwable t) {
                      return new ParameterizedMessage("{} {}", Arrays.stream(args).toArray(Object[]::new), t);
                  }
              }
              """
          )
        );
    }

    @Test
    void markerManagerGetMarkerWithParent() {
        //language=java
        rewriteRun(
          java(
            """
              import org.apache.logging.log4j.Marker;
              import org.apache.logging.log4j.MarkerManager;

              class Test {
                  Marker child(Marker parent) {
                      return MarkerManager.getMarker("child", parent);
                  }
              }
              """,
            """
              import org.apache.logging.log4j.Marker;
              import org.apache.logging.log4j.MarkerManager;

              class Test {
                  Marker child(Marker parent) {
                      return MarkerManager.getMarker("child").addParents(parent);
                  }
              }
              """
          )
        );
    }

    @Test
    void fullyQualifiedConstructorKeepsTheImportsOfTheFile() {
        //language=java
        rewriteRun(
          java(
            """
              package com.acme;

              public class StructuredDataId {
              }
              """
          ),
          java(
            """
              import com.acme.StructuredDataId;

              class Test {
                  StructuredDataId mine = new StructuredDataId();
                  Object log4j = new org.apache.logging.log4j.message.StructuredDataId("origin", 32473, new String[0], new String[0]);
              }
              """,
            """
              import com.acme.StructuredDataId;

              class Test {
                  StructuredDataId mine = new StructuredDataId();
                  Object log4j = new org.apache.logging.log4j.message.StructuredDataId("origin", String.valueOf(32473), new String[0], new String[0]);
              }
              """
          )
        );
    }

    @Nested
    class NoChange {

        @Test
        void objectArrayParameterizedMessage() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.apache.logging.log4j.message.ParameterizedMessage;

                  class Test {
                      ParameterizedMessage message(Object[] args, Throwable t) {
                          return new ParameterizedMessage("{} {}", args, t);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void superConstructorCallInSubclass() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.apache.logging.log4j.message.StructuredDataId;

                  class MyId extends StructuredDataId {
                      MyId(String[] required, String[] optional) {
                          super("origin", 32473, required, optional);
                      }
                  }
                  """
              )
            );
        }

        @Test
        void anonymousSubclass() {
            //language=java
            rewriteRun(
              java(
                """
                  import org.apache.logging.log4j.message.StructuredDataId;

                  class Test {
                      StructuredDataId id = new StructuredDataId("origin", 32473, new String[0], new String[0], 32) {
                          @Override
                          public String toString() {
                              return "custom";
                          }
                      };
                  }
                  """
              )
            );
        }
    }
}
