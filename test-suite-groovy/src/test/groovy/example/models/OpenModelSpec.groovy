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

import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import spock.lang.Specification

import static example.support.BindingHarness.bindingFailure

// The Groovy suite runs on the JVM: a hand-written class and a record implement the open model interface of an interfaceTypes type,
// and both bind through the introspection of the interface.
class OpenModelSpec extends Specification {

    private static final Map<String, Object> INERT = ['micronaut.graphql.tools.allow.inert-directives': ['open']]

    private static def execute(ApplicationContext context, String query) {
        GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build().execute(query)
    }

    void 'a hand-written class and a record bind through the interface'() {
        given:
        def context = ApplicationContext.run(INERT, OpenModelFixtures.OPEN)

        when:
        def result = execute(context, '{ entities { id name nickname tags } }')

        then:
        result.errors.isEmpty()
        result.getData().entities == [
                [id: 'w-1', name: 'wrapped w-1', nickname: null, tags: ['wrapped']],
                [id: 's-1', name: 'snap', nickname: 'sn', tags: ['a', 'b']]]

        cleanup:
        context.close()
    }

    void 'a getter that only the implementation declares is not a property'() {
        given:
        def context = ApplicationContext.run(INERT, OpenModelFixtures.OPEN)

        when:
        def result = execute(context, '{ entities { source } }')

        then:
        result.errors.size() == 1
        result.errors[0].message.contains('source')

        cleanup:
        context.close()
    }

    void 'a type resolver reads the member that only the implementation declares'() {
        given:
        def context = ApplicationContext.run(INERT, OpenModelFixtures.RESOLVED)

        when:
        def result = execute(context, '{ entities { id source } }')

        then:
        result.errors.isEmpty()
        result.getData().entities == [[id: 'w-1', source: 'remote'], [id: 's-1', source: 'local']]

        cleanup:
        context.close()
    }

    void 'the marker directive needs to be inert or wired'() {
        when:
        ApplicationContext.run([:], OpenModelFixtures.UNLISTED).close()

        then:
        Throwable caught = thrown(Exception)
        SchemaBindingException e = bindingFailure(caught)
        e.code == BindingCode.UNWIRED_DIRECTIVE
        e.message.contains('@open (Entity)')
    }
}
