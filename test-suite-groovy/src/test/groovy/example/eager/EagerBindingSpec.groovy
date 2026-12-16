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
package example.eager

import example.graphql.type.Error
import graphql.schema.GraphQLSchema
import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.context.env.Environment
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.io.ResourceResolver
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.runtime.server.EmbeddedServer
import jakarta.inject.Singleton
import spock.lang.Specification

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

import static example.support.BindingHarness.bindingFailure

@Factory
@Requires(env = 'broken-binding')
class BrokenBindingFactory {

    @Bean
    @Singleton
    @Replaces(TypeDefinitionRegistry)
    TypeDefinitionRegistry brokenTypeDefinitionRegistry(ResourceResolver resourceResolver) {
        SchemaParser parser = new SchemaParser()
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(parser.parse(resourceResolver.getResourceAsStream('classpath:schema.graphqls').orElseThrow().newReader()))
        registry.merge(parser.parse('extend type Query { unbound: String }'))
        registry
    }
}

@Factory
@Requires(env = ReturnTypeContractFactory.ENVIRONMENT)
class ReturnTypeContractFactory {

    static final String ENVIRONMENT = 'return-type-contract'
    static final String CASE_PROPERTY = 'test.return-type-contract.case'

    @Bean
    @Singleton
    @Replaces(TypeDefinitionRegistry)
    TypeDefinitionRegistry typeDefinitionRegistry(ResourceResolver resourceResolver, Environment environment) {
        String testCase = environment.getProperty(CASE_PROPERTY, String).orElseThrow()
        if (!(testCase in ['list-mismatch', 'scalar-mismatch', 'scalar-match'])) {
            throw new IllegalArgumentException('Unknown return type contract test case.')
        }
        String listType = testCase == 'list-mismatch' ? 'Error!' : '[Error!]!'
        String scalarType = testCase == 'scalar-mismatch' ? 'String!' : 'Int!'
        String extension = "extend type Query { listMismatch: ${listType} scalarMismatch: ${scalarType} scalarMatch: Int! }"

        SchemaParser parser = new SchemaParser()
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(parser.parse(resourceResolver.getResourceAsStream('classpath:schema.graphqls').orElseThrow().newReader()))
        registry.merge(parser.parse(extension))
        registry
    }
}

@Singleton
@GraphQLRootResolver
@Requires(env = ReturnTypeContractFactory.ENVIRONMENT)
class ReturnTypeContractQuery {

    CompletionStage<List<Error>> listMismatch() {
        CompletableFuture.completedFuture(Collections.emptyList())
    }

    CompletionStage<Integer> scalarMismatch() {
        CompletableFuture.completedFuture(1)
    }

    CompletionStage<Integer> scalarMatch() {
        CompletableFuture.completedFuture(1)
    }
}

class EagerBindingSpec extends Specification {

    static final Map<String, Object> PORT = ['micronaut.server.port': -1]

    def 'a valid schema starts the server with the schema already bound'() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, PORT)

        then:
        server.applicationContext.getBean(GraphQLSchema).queryType.getFieldDefinition('allBooks') != null

        cleanup:
        server?.close()
    }

    def 'a broken binding fails the server start'() {
        when:
        ApplicationContext.run(EmbeddedServer, PORT, 'broken-binding')

        then:
        BeanInstantiationException e = thrown()
        bindingFailure(e).message.contains('Query.unbound')
    }

    def 'a wrapped list return cannot bind to one abstract value'() {
        when:
        ApplicationContext.run(EmbeddedServer, contractPort('list-mismatch'), ReturnTypeContractFactory.ENVIRONMENT)

        then:
        BeanInstantiationException e = thrown()
        assertReturnTypeMismatch(e, 'Query.listMismatch', 'listMismatch')
    }

    def 'a wrapped scalar return cannot bind to another built in scalar'() {
        when:
        ApplicationContext.run(EmbeddedServer, contractPort('scalar-mismatch'), ReturnTypeContractFactory.ENVIRONMENT)

        then:
        BeanInstantiationException e = thrown()
        assertReturnTypeMismatch(e, 'Query.scalarMismatch', 'scalarMismatch')
    }

    def 'a wrapped built in scalar return binds to its matching schema type'() {
        when:
        EmbeddedServer server = ApplicationContext.run(EmbeddedServer, contractPort('scalar-match'),
                ReturnTypeContractFactory.ENVIRONMENT)

        then:
        server.applicationContext.getBean(GraphQLSchema).queryType.getFieldDefinition('scalarMatch') != null

        cleanup:
        server?.close()
    }

    private static Map<String, Object> contractPort(String testCase) {
        PORT + [(ReturnTypeContractFactory.CASE_PROPERTY): testCase]
    }

    private static void assertReturnTypeMismatch(BeanInstantiationException exception, String coordinate, String method) {
        SchemaBindingException failure = bindingFailure(exception)
        assert failure.code == BindingCode.INCORRECT_CLASS_MAPPING
        assert failure.coordinate == coordinate
        assert failure.message.contains("GraphQL coordinate: ${coordinate}")
        assert failure.message.contains('Mapped method: ')
        assert failure.message.contains("Mapped method: ${method}()")
    }
}
