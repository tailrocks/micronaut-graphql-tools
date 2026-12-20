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
package example.discovery;

import graphql.schema.idl.TypeDefinitionRegistry;
import io.micronaut.context.ApplicationContext;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources;
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration;
import io.micronaut.graphql.tools.internal.discovery.SchemaDiscovery;
import io.micronaut.graphql.tools.internal.discovery.SchemaDiscoveryFactory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

// Runs on the JVM and as a native binary (nativeTest): the schema files are found from the index
// META-INF/micronaut-graphql-tools/schema-index.txt, which the graphqlSchemaIndex task writes at build time.
class SchemaDiscoveryTest {

    private static final List<String> LOCATIONS = List.of("classpath:discovery/**/*.graphqls");

    @Test
    void theIndexFindsTheSchemaFilesAndTheImplicitRootsApply() {
        SchemaSources.Loaded loaded = SchemaDiscovery.discover(LOCATIONS, getClass().getClassLoader(), true);

        assertEquals(List.of("discovery/query.graphqls", "discovery/types/library.graphqls"), loaded.read());
        TypeDefinitionRegistry registry = loaded.registry();
        SchemaSources.addImplicitRoots(registry);
        assertTrue(registry.getType("Library").isPresent());
        assertEquals("Query", registry.schemaDefinition().orElseThrow().getOperationTypeDefinitions().get(0)
                .getTypeName().getName());
    }

    @Test
    void theDefaultStrategyReadsTheSameFilesWhateverTheRuntime() {
        assertEquals(SchemaDiscovery.discover(LOCATIONS, getClass().getClassLoader(), true).read(),
                SchemaDiscovery.discover(LOCATIONS, getClass().getClassLoader()).read());
    }

    @Test
    void theExpectedFilesThatMatchTheIndexStartTheDiscovery() {
        assertEquals(List.of("discovery/query.graphqls", "discovery/types/library.graphqls"),
                SchemaDiscovery.discover(LOCATIONS, getClass().getClassLoader(), true, null,
                        List.of("discovery/types/library.graphqls", "/discovery/query.graphqls")).read());
    }

    @Test
    void anExpectedListThatDiffersFromTheIndexFailsWithOneMessage() {
        Exception e = assertThrows(Exception.class, () -> SchemaDiscovery.discover(LOCATIONS, getClass().getClassLoader(), true, null,
                List.of("discovery/query.graphqls", "discovery/orders.graphqls")));

        assertTrue(e.getMessage().contains("missing [discovery/orders.graphqls]; unexpected [discovery/types/library.graphqls]"), e.getMessage());
    }

    private static final String MAX_TOKENS = "micronaut.graphql.tools.schema.max-tokens";

    @Test
    void aRoomyTokenLimitReadsTheSchemaFromTheIndex() {
        assertEquals(List.of("discovery/query.graphqls", "discovery/types/library.graphqls"),
                SchemaDiscovery.discover(LOCATIONS, getClass().getClassLoader(), true, 1000).read());
    }

    @Test
    void aFileOverTheTokenLimitFailsAndNamesTheKeyAndTheLimit() {
        Exception e = assertThrows(Exception.class,
                () -> SchemaDiscovery.discover(LOCATIONS, getClass().getClassLoader(), true, 5));

        assertTrue(e.getMessage().contains(MAX_TOKENS), e.getMessage());
        assertTrue(e.getMessage().contains("5 tokens"), e.getMessage());
    }

    @Test
    void theConfiguredTokenLimitReachesTheDiscoveryOfTheApplication() {
        Map<String, Object> locations = Map.of("micronaut.graphql.tools.schema.locations", List.of("classpath:discovery/**/*.graphqls"));
        try (ApplicationContext roomy = ApplicationContext.run(withLimit(locations, 1000))) {
            assertTrue(discovered(roomy).getType("Library").isPresent());
        }
        Exception e = assertThrows(Exception.class, () -> {
            try (ApplicationContext tight = ApplicationContext.run(withLimit(locations, 5))) {
                discovered(tight);
            }
        });
        assertTrue(messages(e).contains(MAX_TOKENS), messages(e));
        assertTrue(messages(e).contains("5 tokens"), messages(e));
    }

    // The suite defines its own TypeDefinitionRegistry beans, which make the discovered one a missing bean: call the factory method with the bound configuration.
    private static TypeDefinitionRegistry discovered(ApplicationContext context) {
        return new SchemaDiscoveryFactory().discoveredTypeDefinitionRegistry(context, context.getBean(GraphQLToolsConfiguration.class));
    }

    private static Map<String, Object> withLimit(Map<String, Object> base, int limit) {
        Map<String, Object> all = new java.util.HashMap<>(base);
        all.put(MAX_TOKENS, limit);
        return all;
    }

    private static String messages(Throwable t) {
        StringBuilder all = new StringBuilder();
        for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
            all.append(c.getMessage()).append('\n');
        }
        return all.toString();
    }

}
