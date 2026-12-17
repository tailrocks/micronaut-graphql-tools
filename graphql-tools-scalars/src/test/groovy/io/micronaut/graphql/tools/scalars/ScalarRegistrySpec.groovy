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
package io.micronaut.graphql.tools.scalars

import jakarta.inject.Singleton
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping

/** Checks the registered scalar bean set; execution behavior is shared by the TCK scenarios. */
class ScalarRegistrySpec extends AbstractScalarsSpec {

    static final String MINIMAL = 'ScalarRegistrySpec.minimal'

    void "the master switch turns every scalar mapping off"() {
        when:
        startContext('schema { query: Query } type Query { ok: String }', MINIMAL,
                ['micronaut.graphql.tools.scalars.enabled': 'false'])

        then:
        applicationContext.getBeansOfType(GraphQLScalarMapping).isEmpty()
    }

    void "the module registers every standard scalar that is on by default once"() {
        when:
        startContext('schema { query: Query } type Query { ok: String }', MINIMAL)
        def names = applicationContext.getBeansOfType(GraphQLScalarMapping)*.name

        then:
        names.toSorted() == StandardScalar.values().findAll { it != StandardScalar.DATE }*.getDefaultName().toSorted()
        !names.contains('Date')
    }

    @Requires(property = 'spec.name', value = MINIMAL)
    @Singleton
    @GraphQLRootResolver
    static class MinimalQuery {

        String ok() {
            'ok'
        }

    }

}
