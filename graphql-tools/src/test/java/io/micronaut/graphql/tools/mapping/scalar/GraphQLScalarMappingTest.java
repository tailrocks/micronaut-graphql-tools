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
package io.micronaut.graphql.tools.mapping.scalar;

import graphql.GraphQL;
import graphql.scalars.ExtendedScalars;
import graphql.schema.GraphQLScalarType;
import graphql.schema.idl.SchemaParser;
import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.context.ApplicationContext;
import io.micronaut.context.ApplicationContextBuilder;
import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;
import io.micronaut.context.exceptions.BeanInstantiationException;
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.exceptions.SchemaBindingException;
import io.micronaut.graphql.tools.internal.exceptions.mapping.ScalarMappingNotProvidedException;
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Direct mapping contracts and the negative diagnostic assertion that the corpus cannot express. */
class GraphQLScalarMappingTest {

    static final String BROKEN_BARE = "GraphQLScalarMappingSpec.brokenBare";

    private ApplicationContext applicationContext;

    private void startContext(String graphQlSchema, String specName) {
        // The lazy binding of the Spock base: the binding is started on the first use of the GraphQL bean.
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("micronaut.graphql.tools.eager-init", false);
        properties.put("spec.name", specName);
        properties.put("micronaut.graphql.tools.manifest.enabled", true);
        ApplicationContextBuilder builder = ApplicationContext.builder(properties, "test");
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry();
        registry.merge(new SchemaParser().parse(graphQlSchema));
        builder.singletons(registry);
        applicationContext = builder.start();
    }

    @AfterEach
    void closeContext() {
        if (applicationContext != null) {
            applicationContext.close();
        }
    }

    @Test
    void aBrokenUnrelatedGraphQLScalarTypeBeanDoesNotHideTheMissingMappingError() {
        startContext("""
                scalar LocalDate

                schema { query: Query }

                type Query {
                  today: LocalDate
                }
                """, BROKEN_BARE);

        BeanInstantiationException e = assertThrows(BeanInstantiationException.class,
                () -> applicationContext.getBean(GraphQL.class));

        assertTrue(e.getCause() instanceof SchemaBindingException);
        SchemaBindingException cause = (SchemaBindingException) e.getCause();
        assertEquals(BindingCode.SCALAR_MAPPING_NOT_PROVIDED, cause.getCode());
        assertEquals("LocalDate", ((ScalarMappingNotProvidedException) cause).getScalarName());
        assertFalse(cause.getMessage().contains("Found a GraphQLScalarType bean"));
    }

    @Test
    void aMappingMustDeclareOutputOrInputClasses() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> GraphQLScalarMapping.builder(ExtendedScalars.Json).build());

        assertEquals("The mapping of the scalar JSON declares neither output nor input classes.", e.getMessage());
    }

    @Test
    void primitivesMatchTheirWrapperClasses() {
        GraphQLScalarMapping mapping = GraphQLScalarMapping.of(ExtendedScalars.GraphQLLong, Long.class);

        assertTrue(mapping.isOutputClass(long.class));
        assertTrue(mapping.isInputClass(long.class));
        assertTrue(mapping.isOutputClass(Long.class));
        assertFalse(mapping.isInputClass(Number.class));
        assertFalse(mapping.isOutputClass(Number.class));
    }

    @Requires(property = "spec.name", value = BROKEN_BARE)
    @Factory
    static class BrokenScalarTypes {

        @Bean
        @Singleton
        GraphQLScalarType brokenScalar() {
            throw new IllegalStateException("broken scalar bean");
        }

    }

    @Requires(property = "spec.name", value = BROKEN_BARE)
    @Singleton
    @GraphQLRootResolver
    static class Query {

        LocalDate today() {
            return null;
        }

    }

}
