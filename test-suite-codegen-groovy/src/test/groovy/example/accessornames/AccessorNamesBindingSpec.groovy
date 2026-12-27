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
package example.accessornames

import example.accessornames.model.AccessorDevice
import example.accessornames.model.AccessorEntry
import example.accessornames.model.AccessorKeyword
import example.accessornames.model.AccessorPhone
import example.accessornames.model.AccessorTagged
import graphql.GraphQL
import graphql.schema.GraphQLSchema
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import spock.lang.Specification

// The names that Micronaut's introspection derives from an accessor differ from the schema names for some fields (getIOSVersion is the property
// IOSVersion, getUpper is upper). An application with generated open interfaces and models starts and answers them all, whoever implements the
// interface. iPadVersion is mapped with identifierMappings, which keeps working.
class AccessorNamesBindingSpec extends Specification {

    def 'an application binds fields whose accessor names another property'() {
        given:
        def context = ApplicationContext.run([
                'accessor-names.probe'                          : 'true',
                'micronaut.graphql.tools.schema.locations'      : 'classpath:graphql/schema.graphqls,' +
                        'classpath:accessor-names-types/types.graphqls,classpath:accessor-names-query/query.graphqls',
                'micronaut.graphql.tools.strict'                : 'false',
                'micronaut.graphql.tools.manifest.enabled'      : 'false',
                'micronaut.graphql.tools.allow.inert-directives': 'asInterface,open'])

        when:
        def result = GraphQL.newGraphQL(context.getBean(GraphQLSchema)).build().execute(
                '{ accessorDevice { iOSVersion aB Upper X Uri URL xIndex iPad' +
                        'Version } accessorPhone { iOSVersion aB Upper } accessorTagged { __typename iOSVersion aB Upper } accessorKeyword { case title default new { name } } }')

        then:
        result.errors.isEmpty()
        result.getData().accessorDevice == [iOSVersion: 'iOSVersion', aB: 'aB', Upper: 'Upper', X: 'X', Uri: 'Uri', URL: 'URL', xIndex: 'xIndex', iPadVersion: 'iPadVersion']
        result.getData().accessorPhone == [iOSVersion: 'iOSVersion', aB: 'aB', Upper: 'Upper']
        result.getData().accessorKeyword == [case: 'case', title: 'title', default: ['default'], new: [[name: 'new']]]
        result.getData().accessorTagged == [__typename: 'AccessorPhone', iOSVersion: 'iOSVersion', aB: 'aB', Upper: 'Upper']

        cleanup:
        context.close()
    }

    static final class HandWrittenDevice implements AccessorDevice {
        @Override
        String getIOSVersion() {
            'iOSVersion'
        }
        @Override
        String getAB() {
            'aB'
        }
        @Override
        String getUpper() {
            'Upper'
        }
        @Override
        String getX() {
            'X'
        }
        @Override
        String getUri() {
            'Uri'
        }
        @Override
        String getURL() {
            'URL'
        }
        @Override
        String getXIndex() {
            'xIndex'
        }
        @Override
        String getIpadVersion() {
            'iPadVersion'
        }
    }

    @Singleton
    @Requires(property = 'accessor-names.probe', value = 'true')
    @GraphQLRootResolver
    static class Queries {
        AccessorDevice accessorDevice() {
            new HandWrittenDevice()
        }

        AccessorKeyword accessorKeyword() {
            new AccessorKeyword('case', 'title', ['default'], [new AccessorEntry('new')])
        }

        AccessorPhone accessorPhone() {
            new AccessorPhone('iOSVersion', 'aB', 'Upper')
        }

        AccessorTagged accessorTagged() {
            accessorPhone()
        }
    }
}
