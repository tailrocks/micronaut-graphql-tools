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
package io.micronaut.graphql.tools.mapping.input

import jakarta.inject.Singleton
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.input.ArgumentValue
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.annotation.GraphQLInput
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import org.intellij.lang.annotations.Language
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.binding.BindingCode

class ArgumentOmissionSpec extends AbstractSpec {

    static final String SPEC_NON_NULL = "ArgumentOmissionSpecNonNull"
    static final String SPEC_LIST_ELEMENT = "ArgumentOmissionSpecListElement"
    static final String SPEC_READ_ONLY = "ArgumentOmissionSpecReadOnly"
    static final String SPEC_SHARED_CLASS = "ArgumentOmissionSpecSharedClass"
    static final String SPEC_SHARED_CLASS_REVERSED = "ArgumentOmissionSpecSharedClassReversed"

    static final Map DETECT = [:]

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  update(name: String, color: Color, limit: Int = 10, profile: ProfileInput): String!
}

enum Color {
  RED
  GREEN
}

input ProfileInput {
  nickname: String
  color: Color = GREEN
  tags: [String]
  address: AddressInput
}

input AddressInput {
  city: String
  zip: String
}
"""

    void "ArgumentValue on a non-null type fails the startup"() {
        given:
        @Language("GraphQL")
        String schema = """
schema {
  query: Query
}

type Query {
  rename(name: String!): String
}
"""
        startContext(schema, SPEC_NON_NULL, DETECT)

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.UNSUPPORTED_INPUT_TYPE
        e.cause.reason == "${ArgumentValue.name} is only allowed for a nullable GraphQL type, the type is String!."
    }

    void "ArgumentValue as a list element fails the startup"() {
        given:
        @Language("GraphQL")
        String schema = """
schema {
  query: Query
}

type Query {
  tag(tags: [String]): String
}
"""
        startContext(schema, SPEC_LIST_ELEMENT, DETECT)

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.UNSUPPORTED_INPUT_TYPE
        e.cause.reason == "${ArgumentValue.name} is not allowed inside a list: a list element cannot be omitted."
    }

    void "a read-only ArgumentValue property fails the startup"() {
        given:
        startContext(SCHEMA, SPEC_READ_ONLY, DETECT)

        when:
        getGraphQLBean()

        then:
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.UNSUPPORTED_INPUT_TYPE
        e.cause.message == """[unsupported-input-type] The Java type is not supported for this argument or input field: ${ArgumentValue.name} needs a writable property: it is set to omitted() when the client leaves it out.
  GraphQL coordinate: ProfileInput.nickname (line 16, column 3)
  Mapped class: ${ReadOnlyProfileInput.name}
  Mapped property: nickname"""
    }

    @Language("GraphQL")
    static final String SHARED_SCHEMA = """
schema {
  query: Query
}

type Query {
  create(input: CreateW): String
  rename(input: RenameW): String
}

input CreateW {
  name: String
  email: String
}

input RenameW {
  name: String
}
"""

    @Language("GraphQL")
    static final String SHARED_SCHEMA_REVERSED = """
schema {
  query: Query
}

type Query {
  rename(input: RenameW): String
  create(input: CreateW): String
}

input RenameW {
  name: String
}

input CreateW {
  name: String
  email: String
}
"""

    void "a class backing two input types keeps the omitted properties of both"() {
        given:
        startContext(schema, spec, DETECT + [(GraphQLToolsConfiguration.PREFIX + '.checks.unmapped-input-property'): 'ignore'])

        expect:
        result('create', '{ create(input: {name: "a"}) }') == 'name=value(a) email=omitted'
        result('create', '{ create(input: {email: null}) }') == 'name=omitted email=null'
        result('rename', '{ rename(input: {name: "b"}) }') == 'name=value(b) email=omitted'
        result('rename', '{ rename(input: {}) }') == 'name=omitted email=omitted'

        where:
        schema                 | spec
        SHARED_SCHEMA          | SPEC_SHARED_CLASS
        SHARED_SCHEMA_REVERSED | SPEC_SHARED_CLASS_REVERSED
    }

    void "ArgumentValue states"() {
        expect:
        ArgumentValue.omitted().isOmitted()
        !ArgumentValue.omitted().isNull()
        !ArgumentValue.omitted().isPresent()
        !ArgumentValue.omitted().hasValue()
        !ArgumentValue.ofNullable(null).hasValue()
        ArgumentValue.ofNullable('a').hasValue()
        !ArgumentValue.ofNullable(null).isPresent()
        ArgumentValue.ofNullable(null).isNull()
        !ArgumentValue.ofNullable(null).isOmitted()
        ArgumentValue.ofNullable('a').isPresent()
        ArgumentValue.ofNullable('a').getRequired() == 'a'
        ArgumentValue.ofNullable(null).orElse('b') == 'b'
        ArgumentValue.ofNullable('a') == ArgumentValue.ofNullable('a')
        ArgumentValue.omitted() != ArgumentValue.ofNullable(null)

        when:
        ArgumentValue.omitted().getRequired()

        then:
        thrown(NoSuchElementException)
    }

    void "ArgumentValue asOptional and ifPresent: only a provided non-null value is present"() {
        given:
        def seen = []

        expect:
        ArgumentValue.omitted().asOptional() == Optional.empty()
        ArgumentValue.ofNullable(null).asOptional() == Optional.empty()
        !ArgumentValue.ofNullable(null).isOmitted()
        ArgumentValue.ofNullable('a').asOptional() == Optional.of('a')

        when:
        ArgumentValue.omitted().ifPresent { seen << it }
        ArgumentValue.ofNullable(null).ifPresent { seen << it }
        ArgumentValue.ofNullable('a').ifPresent { seen << it }

        then:
        seen == ['a']
    }

    private String result(String field, String query) {
        def result = executeQuery(query)
        assert result.errors.isEmpty()
        return result.data[field]
    }

    static String show(Object value) {
        if (value instanceof ArgumentValue) {
            ArgumentValue argumentValue = (ArgumentValue) value
            if (argumentValue.omitted) {
                return 'omitted'
            }
            if (argumentValue.null) {
                return 'null'
            }
            def inner = argumentValue.value
            return inner instanceof Enum ? "value(${inner} ${inner.class.simpleName})" : "value(${show(inner)})"
        }
        return String.valueOf(value)
    }

    @Requires(property = 'spec.name', value = SPEC_NON_NULL)
    @Singleton
    @GraphQLRootResolver
    static class NonNullQuery {
        String rename(ArgumentValue<String> name) {
            return null
        }
    }

    @Requires(property = 'spec.name', value = SPEC_LIST_ELEMENT)
    @Singleton
    @GraphQLRootResolver
    static class ListElementQuery {
        String tag(List<ArgumentValue<String>> tags) {
            return null
        }
    }

    @Requires(property = 'spec.name', value = SPEC_READ_ONLY)
    @Singleton
    @GraphQLRootResolver
    static class ReadOnlyQuery {
        String update(String name, Color color, Integer limit, ReadOnlyProfileInput profile) {
            return null
        }
    }

    @GraphQLInput
    static class ReadOnlyProfileInput {
        Color color
        List<String> tags
        AddressInput address

        ArgumentValue<String> getNickname() {
            return ArgumentValue.omitted()
        }
    }

    @GraphQLInput
    static class AddressInput {
        String city
        String zip
    }


    @Requires(property = 'spec.name', value = SPEC_SHARED_CLASS)
    @Singleton
    @GraphQLRootResolver
    static class SharedQuery {
        String create(SharedW input) {
            return "name=${show(input.name)} email=${show(input.email)}"
        }

        String rename(SharedW input) {
            return "name=${show(input.name)} email=${show(input.email)}"
        }
    }

    @Requires(property = 'spec.name', value = SPEC_SHARED_CLASS_REVERSED)
    @Singleton
    @GraphQLRootResolver
    static class SharedReversedQuery {
        String create(SharedW input) {
            return "name=${show(input.name)} email=${show(input.email)}"
        }

        String rename(SharedW input) {
            return "name=${show(input.name)} email=${show(input.email)}"
        }
    }

    @GraphQLInput
    static class SharedW {
        ArgumentValue<String> name
        ArgumentValue<String> email
    }

    @Introspected
    static enum Color {
        RED,
        GREEN
    }

}
