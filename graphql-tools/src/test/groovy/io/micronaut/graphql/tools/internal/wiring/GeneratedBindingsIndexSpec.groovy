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
package io.micronaut.graphql.tools.internal.wiring

import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.BeanContext
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.binding.internal.manifest.SchemaHash
import io.micronaut.graphql.tools.generated.GraphQLGeneratedBindings
import io.micronaut.graphql.tools.internal.exceptions.configuration.GeneratedBindingsMismatchException
import spock.lang.Specification

import java.util.function.Predicate

class GeneratedBindingsIndexSpec extends Specification {

    static final TypeDefinitionRegistry REGISTRY = new SchemaParser().parse('type Query { book(id: ID): String }')
    static final String ACTUAL = SchemaHash.sha256(REGISTRY, { String name -> GraphQLSpecifiedDirectives.isProvided(name) } as Predicate)

    def "without generated bindings the index selects nothing and the ordinary binder runs"() {
        given:
        def context = Stub(BeanContext) { getBeansOfType(GraphQLGeneratedBindings) >> [] }

        when:
        def index = GeneratedBindingsIndex.select(context, REGISTRY, true)

        then:
        noExceptionThrown()
        index.root('Query.book', Object).empty
    }

    def "a fingerprint mismatch fails startup in strict mode"() {
        given:
        def context = Stub(BeanContext) { getBeansOfType(GraphQLGeneratedBindings) >> [new Candidate('not-the-schema')] }

        when:
        GeneratedBindingsIndex.select(context, REGISTRY, true)

        then:
        def failure = thrown(GeneratedBindingsMismatchException)
        failure.code == BindingCode.GENERATED_SCHEMA_MISMATCH
        failure.message.contains('does not match the runtime schema')
    }

    def "a fingerprint mismatch in non-strict mode falls back to the ordinary binder"() {
        given:
        def candidate = new Candidate('not-the-schema')
        def context = Stub(BeanContext) { getBeansOfType(GraphQLGeneratedBindings) >> [candidate] }

        when:
        def index = GeneratedBindingsIndex.select(context, REGISTRY, false)

        then:
        noExceptionThrown()
        !candidate.registered
        index.root('Query.book', Object).empty
    }

    def "a candidate whose fingerprint matches the schema registers its bindings"() {
        given:
        def candidate = new Candidate(ACTUAL)
        def context = Stub(BeanContext) { getBeansOfType(GraphQLGeneratedBindings) >> [candidate] }

        when:
        GeneratedBindingsIndex.select(context, REGISTRY, true)

        then:
        candidate.registered
    }

    static class Candidate implements GraphQLGeneratedBindings {

        private final String schemaSha256
        boolean registered

        Candidate(String schemaSha256) {
            this.schemaSha256 = schemaSha256
        }

        @Override
        String getSchemaSha256() {
            return schemaSha256
        }

        @Override
        void register(GraphQLGeneratedBindings.Registrar registrar) {
            registered = true
        }
    }
}
