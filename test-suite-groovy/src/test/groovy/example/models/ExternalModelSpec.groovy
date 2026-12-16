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
package example.models

import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import spock.lang.Specification

import static example.support.BindingHarness.failure
import static example.support.BindingHarness.run

// The Groovy suite runs on the JVM: classes without an annotation bind through the introspections that @GraphQLModels generates.
class ExternalModelSpec extends Specification {

    void 'listed classes bind without any other annotation'() {
        expect:
        run(ExternalModelFixtures.CLASSES, '{ atlas { title region { name } pages } atlases { title } }') ==
                [atlas  : [title: 'World', region: [name: 'Europe'], pages: 320],
                 atlases: [[title: 'World'], [title: 'Roads']]]
    }

    void 'the classes of a listed package bind'() {
        expect:
        run(ExternalModelFixtures.PACKAGE, '{ chart { label axis { unit } } }') ==
                [chart: [label: 'Sales', axis: [unit: 'EUR']]]
    }

    void 'a returned class that nothing lists fails the startup with the class and the field'() {
        when:
        def e = failure(ExternalModelFixtures.MISSING)

        then:
        e instanceof SchemaBindingException
        e.message.startsWith('[class-not-introspected]')
        e.message.contains('example.external.unlisted.Unlisted')
        e.message.contains('GraphQL coordinate: Query.unlisted')
        e.message.contains('@GraphQLModels')
    }

    void 'a class reached through a property that nothing lists fails the startup with the field'() {
        when:
        def e = failure(ExternalModelFixtures.NESTED)

        then:
        e instanceof SchemaBindingException
        e.message.startsWith('[class-not-introspected]')
        e.message.contains('example.external.unlisted.Inner')
        e.message.contains('Holder.inner')
    }

}
