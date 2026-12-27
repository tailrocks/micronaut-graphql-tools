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
package io.micronaut.graphql.tools.mapping

import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLField
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import jakarta.inject.Singleton

class PropertyAccessorNameSpec extends AbstractSpec {

    static final String SPEC_NAME = 'PropertyAccessorNameSpec'

    void "a method that names a property whose accessor it is not stays a second member of the field"() {
        when:
        startContext("""
type Query { device: ComputedDevice }
type ComputedDevice { iOSVersion: String }
""", SPEC_NAME)
        getGraphQLBean()

        then:
        Exception e = thrown()
        e.message.contains('[multiple-methods-found]')
    }

    void "a method that names the same field as the accessor of a property is a second member: #type"() {
        when:
        startContext("""
type Query { device: ${type} }
type ${type} { iOSVersion: String }
""", "${SPEC_NAME}.${type}")
        getGraphQLBean()

        then:
        Exception e = thrown()
        e.message.contains('[multiple-methods-found]')

        where:
        type << ['AnnotatedComputedDevice', 'FluentComputedDevice', 'FieldComputedDevice']
    }

    void "a method of a Java or Groovy class with the name of a Kotlin accessor stays a second member of the field: #type"() {
        when:
        startContext("""
type Query { device: ${type} }
type ${type} { ${field} }
""", "${SPEC_NAME}.${type}")
        getGraphQLBean()

        then:
        Exception e = thrown()
        e.message.contains('[multiple-methods-found]')

        where:
        type                  | field
        'IsNamedTextDevice'   | 'isX: String'
        'IsNamedFlagDevice'   | 'isX: Boolean'
        'GroovyTextDevice'    | 'isX: String'
        'GroovyPrefixDevice'  | 'iOSVersion: String'
        'GroovyRenamedDevice' | 'ios: String'
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.AnnotatedComputedDevice')
    @GraphQLRootResolver
    static class RecordQuery {
        AnnotatedComputedDevice device() {
            new AnnotatedComputedDevice('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.FluentComputedDevice')
    @GraphQLRootResolver
    static class FluentQuery {
        FluentComputedDevice device() {
            new FluentComputedDevice()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.FieldComputedDevice')
    @GraphQLRootResolver
    static class FieldQuery {
        FieldComputedDevice device() {
            new FieldComputedDevice()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.IsNamedTextDevice')
    @GraphQLRootResolver
    static class IsNamedTextQuery {
        IsNamedTextDevice device() {
            new IsNamedTextDevice()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.IsNamedFlagDevice')
    @GraphQLRootResolver
    static class IsNamedFlagQuery {
        IsNamedFlagDevice device() {
            new IsNamedFlagDevice()
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = SPEC_NAME)
    @GraphQLRootResolver
    static class Query {
        ComputedDevice device() {
            new ComputedDevice('raw')
        }
    }

    @GraphQLType
    @Introspected(excludes = 'x')
    static final class GroovyTextDevice {
        @GraphQLField('isX')
        String getIsX() {
            'raw'
        }

        @GraphQLField('isX')
        @Deprecated
        String isX() {
            'computed'
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.GroovyTextDevice')
    @GraphQLRootResolver
    static class GroovyTextQuery {
        GroovyTextDevice device() {
            new GroovyTextDevice()
        }
    }

    // a Groovy property iOSVersion is read by getiOSVersion(), so getIOSVersion() is a method of its own
    @GraphQLType
    @Introspected(includes = 'iOSVersion')
    static final class GroovyPrefixDevice {
        @GraphQLField('iOSVersion')
        String iOSVersion = 'raw'

        @GraphQLField('iOSVersion')
        @Deprecated
        String getIOSVersion() {
            'computed'
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.GroovyPrefixDevice')
    @GraphQLRootResolver
    static class GroovyPrefixQuery {
        GroovyPrefixDevice device() {
            new GroovyPrefixDevice()
        }
    }

    // as above, and the field has another name than the property
    @GraphQLType
    @Introspected(includes = 'iOSVersion')
    static final class GroovyRenamedDevice {
        @GraphQLField('ios')
        String iOSVersion = 'raw'

        @GraphQLField('ios')
        @Deprecated
        String getIOSVersion() {
            'computed'
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'PropertyAccessorNameSpec.GroovyRenamedDevice')
    @GraphQLRootResolver
    static class GroovyRenamedQuery {
        GroovyRenamedDevice device() {
            new GroovyRenamedDevice()
        }
    }
}
