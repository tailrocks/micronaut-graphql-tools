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
package io.micronaut.graphql.tools.codegen.schema

import io.micronaut.graphql.tools.binding.internal.manifest.SchemaHash
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources
import io.micronaut.graphql.tools.codegen.DuplicateTypes
import io.micronaut.graphql.tools.internal.wiring.GraphQLSpecifiedDirectives
import spock.lang.Specification

class SchemaFingerprintSpec extends Specification {

    def "codegen fingerprint matches the runtime hash for implicit roots and type extensions"() {
        given:
        List<String> texts = [
                'type Query { book(id: ID!): Book }',
                'type Book { id: ID! title: String }',
                'extend type Book { genre: Genre }',
                'enum Genre { NOVEL }',
                'extend enum Genre { POETRY }',
                'directive @tag on FIELD_DEFINITION'
        ]
        def sources = texts.withIndex().collect { text, index ->
            new SchemaSource("schema-${index}.graphqls", text)
        }
        def diagnostics = []
        def compileTime = SchemaLoader.load(sources, DuplicateTypes.ERROR, null, diagnostics).schema()
        def runtime = SchemaSources.load(sources.collect { new SchemaSources.Source(it.path(), it.text()) }).registry()
        SchemaSources.addImplicitRoots(runtime)

        expect:
        diagnostics.empty
        SchemaFingerprint.sha256(compileTime) == SchemaHash.sha256(runtime) {
            GraphQLSpecifiedDirectives.isProvided(it)
        }
    }

    def "codegen fingerprint matches the runtime hash for explicit roots and custom scalar extensions"() {
        given:
        List<String> texts = [
                'schema { query: Root mutation: Change }',
                'extend schema @tag',
                'type Root { stamp: Moment }',
                'type Change { set(value: Moment!): Moment }',
                'scalar Moment',
                'extend scalar Moment @specifiedBy(url: "https://example.org/moment")',
                'directive @tag on SCHEMA'
        ]
        def sources = texts.withIndex().collect { text, index ->
            new SchemaSource("schema-${index}.graphqls", text)
        }
        def diagnostics = []
        def compileTime = SchemaLoader.load(sources, DuplicateTypes.ERROR, null, diagnostics).schema()
        def runtime = SchemaSources.load(sources.collect { new SchemaSources.Source(it.path(), it.text()) }).registry()
        SchemaSources.addImplicitRoots(runtime)

        expect:
        diagnostics.empty
        SchemaFingerprint.sha256(compileTime) == SchemaHash.sha256(runtime) {
            GraphQLSpecifiedDirectives.isProvided(it)
        }
    }
}
