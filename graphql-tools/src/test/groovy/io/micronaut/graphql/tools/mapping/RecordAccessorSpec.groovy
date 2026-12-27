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
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

class RecordAccessorSpec extends AbstractSpec {

    void "the accessor of a record component that names another field is that component: #type"() {
        when:
        startContext("""
type Query { value: ${type} }
type ${type} { case: String }
""", "RecordAccessorSpec.${type}")
        def result = getGraphQLBean().execute('{ value { case } }')

        then:
        result.errors.empty
        result.data == [value: [case: 'raw']]

        where:
        type << ['RenamedRecord', 'DeclaredAccessorRecord', 'AccessorRenamedRecord']
    }

    void "a record accessor that carries the annotation of its component binds the field: #type"() {
        when:
        startContext("""
type Query { value: ${type} }
type ${type} { ${field}: String }
""", "RecordAccessorSpec.${type}")
        def result = getGraphQLBean().execute("{ value { ${field} } }")

        then:
        result.errors.empty
        result.data == [value: [(field): value]]

        where:
        type                     | field  | value
        'IgnoredComponentRecord' | 'case' | 'shown raw'
        'BareAnnotationRecord'   | 'raw'  | 'raw'
        'GetterOtherRecord'      | 'case' | 'raw'
        'GetterBareRecord'       | 'case' | 'raw'
        'GetterPlainRecord'      | 'case' | 'raw'
        'DifferentNamesRecord'   | 'other' | 'raw'
        'FluentIgnoredGetterRecord' | 'case' | 'raw'
        'ComputedPropertyRecord' | 'size' | 'method raw'
    }

    void "components of a record that take the names of each other bind those fields"() {
        when:
        startContext("""
type Query { value: SwappedRecord }
type SwappedRecord { first: String second: String }
""", 'RecordAccessorSpec.SwappedRecord')
        def result = getGraphQLBean().execute('{ value { first second } }')

        then:
        result.errors.empty
        result.data == [value: [first: 'b', second: 'a']]
    }

    void "a name on the accessor of a component replaces the name on the component"() {
        when:
        startContext("""
type Query { value: DifferentNamesRecord }
type DifferentNamesRecord { case: String }
""", 'RecordAccessorSpec.DifferentNamesRecord')
        getGraphQLBean()

        then:
        Exception e = thrown()
        e.message.contains('[field-not-bound]')
    }

    void "a method of a record that is not the accessor of the component stays a second member of its field: #type"() {
        when:
        startContext("""
type Query { value: ${type} }
type ${type} { case: ${scalar} }
""", "RecordAccessorSpec.${type}")
        getGraphQLBean()

        then:
        Exception e = thrown()
        e.message.contains('[multiple-methods-found]')

        where:
        type                      | scalar
        'SecondMemberRecord'      | 'String'
        'CapitalizedMethodRecord' | 'String'
        'GetterRecord'            | 'String'
        'IsGetterRecord'          | 'Boolean'
        'SetterRecord'            | 'String'
        'InheritedGetterRecord'   | 'String'
        'GetterAndSetterRecord'   | 'String'
        'OtherComponentGetterRecord' | 'String'
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.RenamedRecord')
    @GraphQLRootResolver
    static class RenamedRecordQuery {
        RenamedRecord value() {
            new RenamedRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.DeclaredAccessorRecord')
    @GraphQLRootResolver
    static class DeclaredAccessorRecordQuery {
        DeclaredAccessorRecord value() {
            new DeclaredAccessorRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.AccessorRenamedRecord')
    @GraphQLRootResolver
    static class AccessorRenamedRecordQuery {
        AccessorRenamedRecord value() {
            new AccessorRenamedRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.SecondMemberRecord')
    @GraphQLRootResolver
    static class SecondMemberRecordQuery {
        SecondMemberRecord value() {
            new SecondMemberRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.CapitalizedMethodRecord')
    @GraphQLRootResolver
    static class CapitalizedMethodRecordQuery {
        CapitalizedMethodRecord value() {
            new CapitalizedMethodRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.GetterRecord')
    @GraphQLRootResolver
    static class GetterRecordQuery {
        GetterRecord value() {
            new GetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.IsGetterRecord')
    @GraphQLRootResolver
    static class IsGetterRecordQuery {
        IsGetterRecord value() {
            new IsGetterRecord(true)
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.SetterRecord')
    @GraphQLRootResolver
    static class SetterRecordQuery {
        SetterRecord value() {
            new SetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.InheritedGetterRecord')
    @GraphQLRootResolver
    static class InheritedGetterRecordQuery {
        InheritedGetterRecord value() {
            new InheritedGetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.IgnoredComponentRecord')
    @GraphQLRootResolver
    static class IgnoredComponentRecordQuery {
        IgnoredComponentRecord value() {
            new IgnoredComponentRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.BareAnnotationRecord')
    @GraphQLRootResolver
    static class BareAnnotationRecordQuery {
        BareAnnotationRecord value() {
            new BareAnnotationRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.GetterOtherRecord')
    @GraphQLRootResolver
    static class GetterOtherRecordQuery {
        GetterOtherRecord value() {
            new GetterOtherRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.GetterBareRecord')
    @GraphQLRootResolver
    static class GetterBareRecordQuery {
        GetterBareRecord value() {
            new GetterBareRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.GetterPlainRecord')
    @GraphQLRootResolver
    static class GetterPlainRecordQuery {
        GetterPlainRecord value() {
            new GetterPlainRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.DifferentNamesRecord')
    @GraphQLRootResolver
    static class DifferentNamesRecordQuery {
        DifferentNamesRecord value() {
            new DifferentNamesRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.SwappedRecord')
    @GraphQLRootResolver
    static class SwappedRecordQuery {
        SwappedRecord value() {
            new SwappedRecord('a', 'b')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.FluentIgnoredGetterRecord')
    @GraphQLRootResolver
    static class FluentIgnoredGetterRecordQuery {
        FluentIgnoredGetterRecord value() {
            new FluentIgnoredGetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.GetterAndSetterRecord')
    @GraphQLRootResolver
    static class GetterAndSetterRecordQuery {
        GetterAndSetterRecord value() {
            new GetterAndSetterRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.ComputedPropertyRecord')
    @GraphQLRootResolver
    static class ComputedPropertyRecordQuery {
        ComputedPropertyRecord value() {
            new ComputedPropertyRecord('raw')
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'RecordAccessorSpec.OtherComponentGetterRecord')
    @GraphQLRootResolver
    static class OtherComponentGetterRecordQuery {
        OtherComponentGetterRecord value() {
            new OtherComponentGetterRecord('raw', 'other')
        }
    }
}
