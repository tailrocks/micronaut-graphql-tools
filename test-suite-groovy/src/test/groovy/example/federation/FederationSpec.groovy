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
package example.federation

import io.micronaut.context.ApplicationContext

// The Groovy suite runs on the JVM: a subgraph that serves _service and _entities, with strict mode at its default.
// The caller of these tests is an operator that the guards of the recipe let through; FederationSecuritySpec has the other callers.
class FederationSpec extends FederationRecipeSpec {

    void 'the service field returns the sdl of the subgraph'() {
        given:
        ApplicationContext context = ApplicationContext.run(suiteSettings(), FederationFixtures.FEDERATION)

        when:
        def result = execute(context, '{ _service { sdl } }')
        String sdl = ((result.getData() as Map<String, Object>)._service as Map<String, Object>).sdl

        then:
        result.errors.isEmpty()
        sdl.contains('type Product @key(fields : "id")')
        sdl.contains('type Order @key(fields : "id")')

        cleanup:
        context?.close()
    }

    void 'the regular fields still work'() {
        given:
        ApplicationContext context = ApplicationContext.run(suiteSettings(), FederationFixtures.FEDERATION)

        when:
        def result = execute(context, '{ product(id: "p2") { id name } }')

        then:
        result.errors.isEmpty()
        result.getData() == [product: [id: 'p2', name: 'Product p2']]

        cleanup:
        context?.close()
    }

    void 'invalid representations are errors'() {
        given:
        ApplicationContext context = ApplicationContext.run(suiteSettings(), FederationFixtures.FEDERATION)
        String query = 'query ($r: [_Any!]!) { _entities(representations: $r) { __typename } }'
        List<Object> invalid = [
                ['Product'],
                [[id: 'p1']],
                [[__typename: 7, id: 'p1']],
                [[__typename: 'Unknown', id: 'p1']],
                (0..100).collect { [__typename: 'Product', id: "p${it}".toString()] }
        ]

        expect:
        invalid.every { !execute(context, query, [r: it] as Map<String, Object>).errors.isEmpty() }

        cleanup:
        context?.close()
    }

}
