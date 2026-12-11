/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package example.typeguard;

import example.typeguard.model.Fielded;
import example.typeguard.model.Typed;
import graphql.ExecutionInput;
import graphql.ExecutionResult;
import graphql.GraphQL;
import graphql.schema.GraphQLSchema;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.annotation.Requires;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.security.annotation.Secured;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

// A guard directive on an object type guards the generated class only (#1218): an anonymous request still reaches the fields of the type, over
// the bean models of this suite. The warning unenforced-type-guard says so at generation time; this test pins the behavior until the decision changes.
class TypeGuardTest {

    private static ApplicationContext context;
    private static GraphQL graphQL;

    @BeforeAll
    static void start() {
        context = ApplicationContext.run(Map.of(
                "type-guard.probe", "true",
                "micronaut.graphql.tools.schema.locations", "classpath:graphql/schema.graphqls,classpath:generator/types.graphqls,classpath:query/query.graphqls",
                "micronaut.graphql.tools.strict", "false",
                "micronaut.graphql.tools.manifest.enabled", "false",
                "micronaut.graphql.tools.allow.inert-directives", "open,admin"));
        graphQL = GraphQL.newGraphQL(context.getBean(GraphQLSchema.class)).build();
    }

    @AfterAll
    static void stop() {
        context.close();
    }

    private static ExecutionResult run(String query) {
        return graphQL.execute(ExecutionInput.newExecutionInput(query).build());
    }

    @Test
    void theGeneratedClassCarriesTheGuardAndNoFieldOfItDoes() {
        BeanIntrospection<Typed> introspection = BeanIntrospection.getIntrospection(Typed.class);
        assertEquals(List.of("ADMIN"), Arrays.asList(introspection.getAnnotationMetadata().stringValues(Secured.class)));
        assertEquals(2, introspection.getBeanProperties().size());
        introspection.getBeanProperties().forEach(property ->
                assertEquals(0, property.getAnnotationMetadata().stringValues(Secured.class).length, property.getName()));
    }

    @Test
    void anAnonymousRequestStillReachesTheFieldsOfTheGuardedType() {
        ExecutionResult result = run("{ typed { id secret } }");
        assertTrue(result.getErrors().isEmpty(), result.getErrors().toString());
        assertEquals(Map.of("typed", Map.of("id", "1", "secret", "hidden")), result.getData());
    }

    @Test
    void anAnonymousRequestForAGuardedFieldIsStillDenied() {
        ExecutionResult result = run("{ fielded { id secret } }");
        assertEquals(1, result.getErrors().size(), result.getErrors().toString());
        assertEquals("UNAUTHENTICATED", result.getErrors().get(0).getExtensions().get("code"), result.getErrors().toString());
    }

    @Singleton
    @Requires(property = "type-guard.probe", value = "true")
    @GraphQLRootResolver
    static final class Probe {
        public Typed typed() {
            Typed typed = new Typed();
            typed.setId("1");
            typed.setSecret("hidden");
            return typed;
        }

        public Fielded fielded() {
            Fielded fielded = new Fielded();
            fielded.setId("1");
            fielded.setSecret("hidden");
            return fielded;
        }
    }
}
