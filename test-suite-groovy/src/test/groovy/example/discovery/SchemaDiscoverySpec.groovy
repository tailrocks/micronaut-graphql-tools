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
package example.discovery

import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.internal.discovery.SchemaDiscovery
import io.micronaut.graphql.tools.internal.discovery.SchemaDiscoveryFactory
import spock.lang.Specification

// The Groovy suite runs on the JVM; the schema index is the one the graphqlSchemaIndex task writes at build time.
class SchemaDiscoverySpec extends Specification {

    static final List<String> LOCATIONS = ['classpath:discovery/**/*.graphqls']
    static final String MAX_TOKENS = 'micronaut.graphql.tools.schema.max-tokens'

    void "the index finds the schema files and the implicit roots apply"() {
        when:
        def loaded = SchemaDiscovery.discover(LOCATIONS, getClass().classLoader, true)
        def registry = loaded.registry()
        SchemaSources.addImplicitRoots(registry)

        then:
        loaded.read() == ['discovery/query.graphqls', 'discovery/types/library.graphqls']
        registry.getType('Library').isPresent()
        registry.schemaDefinition().get().operationTypeDefinitions[0].typeName.name == 'Query'
    }

    void "listing the classpath reads the same files as the index"() {
        expect:
        SchemaDiscovery.discover(LOCATIONS, getClass().classLoader, false).read() ==
                SchemaDiscovery.discover(LOCATIONS, getClass().classLoader, true).read()
    }

    void "the expected files that match the index start the discovery"() {
        expect:
        SchemaDiscovery.discover(LOCATIONS, getClass().classLoader, true, null,
                ['discovery/types/library.graphqls', '/discovery/query.graphqls']).read() ==
                ['discovery/query.graphqls', 'discovery/types/library.graphqls']
    }

    void "an expected list that differs from the index fails with one message"() {
        when:
        SchemaDiscovery.discover(LOCATIONS, getClass().classLoader, true, null,
                ['discovery/query.graphqls', 'discovery/orders.graphqls'])

        then:
        def e = thrown(Exception)
        e.message.contains('missing [discovery/orders.graphqls]; unexpected [discovery/types/library.graphqls]')
    }

    void "a roomy token limit reads the schema from the index"() {
        expect:
        SchemaDiscovery.discover(LOCATIONS, getClass().classLoader, true, 1000).read() ==
                ['discovery/query.graphqls', 'discovery/types/library.graphqls']
    }

    void "a file over the token limit fails and names the key and the limit"() {
        when:
        SchemaDiscovery.discover(LOCATIONS, getClass().classLoader, true, 5)

        then:
        def e = thrown(Exception)
        e.message.contains(MAX_TOKENS)
        e.message.contains('5 tokens')
    }

    void "a roomy configured token limit reaches the discovery of the application"() {
        expect:
        discoveredWithLimit(1000).getType('Library').isPresent()
    }

    void "a tight configured token limit fails the discovery of the application and names the key"() {
        when:
        discoveredWithLimit(5)

        then:
        def e = thrown(Exception)
        def messages = messagesOf(e)
        messages.contains(MAX_TOKENS)
        messages.contains('5 tokens')
    }

    // The suite defines its own TypeDefinitionRegistry beans, which make the discovered one a missing bean: call the factory method with the bound configuration.
    private static TypeDefinitionRegistry discoveredWithLimit(int limit) {
        def properties = [
                'micronaut.graphql.tools.schema.locations': LOCATIONS,
                (MAX_TOKENS): limit,
        ]
        def context = ApplicationContext.run(properties)
        try {
            return new SchemaDiscoveryFactory().discoveredTypeDefinitionRegistry(context, context.getBean(GraphQLToolsConfiguration))
        } finally {
            context.close()
        }
    }

    private static String messagesOf(Throwable t) {
        def all = new StringBuilder()
        for (Throwable c = t; c != null; c = c.cause == c ? null : c.cause) {
            all.append(c.message).append('\n')
        }
        all.toString()
    }
}
