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
package io.micronaut.graphql.tools.customizer

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.schema.idl.SchemaDirectiveWiring
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.context.exceptions.BeanInstantiationException
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.context.BeanRegistration
import io.micronaut.graphql.tools.manifest.BindingManifest
import io.micronaut.graphql.tools.directive.SchemaDirective
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.binding.BindingCode

class UnwiredDirectivesSpec extends AbstractSpec {

    static final String SPEC_NAME = "UnwiredDirectivesSpec"
    static final String SPEC_NAME_WIRED = "UnwiredDirectivesSpec.wired"

    @Language("GraphQL")
    static final String PLACES_SCHEMA = """
schema @audit {
  query: Query
}

directive @audit on SCHEMA
directive @doc on ARGUMENT_DEFINITION
directive @meta(x: Int @doc) on FIELD_DEFINITION
directive @fedKey on FIELD_DEFINITION
directive @fedLink on FIELD_DEFINITION

type Query {
  r: String @meta(x: 1) @fedKey @fedLink
}
"""

    @Language("GraphQL")
    static final String TYPE_NAMED_SCHEMA_SCHEMA = """
schema @audit {
  query: Query
}

directive @audit on SCHEMA
directive @typeDir on OBJECT

type Query {
  r: String
}

type schema @typeDir {
  a: String
}
"""

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

directive @auth on OBJECT | FIELD_DEFINITION | INPUT_FIELD_DEFINITION | ENUM_VALUE
directive @cached(ttl: Int) on ARGUMENT_DEFINITION
directive @unused on FIELD_DEFINITION
directive @upper on FIELD_DEFINITION

type Query {
  me: User @auth
  users: [User] @auth
  items(limit: Int @cached(ttl: 10)): [String]
  old: String @deprecated(reason: "use me")
  shout: String @upper
  amount: Long
}

type User @auth {
  email: String @auth
}

enum Role {
  ADMIN @auth
  USER @deprecated
}

input Filter {
  name: String @auth
}

input Pick @oneOf {
  a: String
  b: String
}

scalar Long @specifiedBy(url: "https://example.com/long")
"""

    static final Map ALLOW = ['micronaut.graphql.tools.allow.unreachable': ['Filter', 'Pick', 'Role']]

    static final String UNWIRED_MESSAGE = """The schema applies directives that have no wiring: @auth (Filter.name, Query.me, Query.users, Role.ADMIN, User and 1 more), @cached (Query.items(limit:)).
  Wire each one with a SchemaDirective bean that names it (SchemaDirective.named, or SchemaDirective.everyElement for a wiring that sees every element), or list it in micronaut.graphql.tools.allow.inert-directives if it has no effect at runtime, or set micronaut.graphql.tools.checks.unwired-directive to warn or ignore."""

    ListAppender<ILoggingEvent> appender

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        checkLogger().addAppender(appender)
        policyLogger().addAppender(appender)
    }

    void cleanup() {
        checkLogger().detachAppender(appender)
        policyLogger().detachAppender(appender)
    }

    void "inert-directives lets the listed directives through and logs them"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ALLOW + ['micronaut.graphql.tools.allow.inert-directives': ['cached', 'auth']])

        when:
        def result = executeQuery('{ me { email } shout amount }')

        then:
        result.errors.isEmpty()
        result.data == [me: [email: 'me@example.com'], shout: 'SHOUT', amount: 1L]
        applicationContext.getBean(BindingManifest).lines.every { !it.startsWith('!unwired-directive ') }
        appender.list.any {
            it.level == Level.INFO && it.formattedMessage == 'Directives without a wiring, declared inert by ' +
                    'micronaut.graphql.tools.allow.inert-directives: @auth, @cached'
        }
    }

    void "with strict false, unwired directives are a WARN that lists them, and !unwired-directive lines"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ALLOW + ['micronaut.graphql.tools.strict': false])

        when:
        def result = executeQuery('{ me { email } shout }')

        then: 'the same directives and coordinates as the error of strict mode'
        result.errors.isEmpty()
        result.data == [me: [email: 'me@example.com'], shout: 'SHOUT']
        appender.list.findAll { it.level == Level.WARN }*.formattedMessage == [
                '[unwired-directive] micronaut.graphql.tools.strict is false, so the startup goes on:\n  ' + UNWIRED_MESSAGE]

        and: 'one line per unwired directive; built-in and wired ones have none'
        applicationContext.getBean(BindingManifest).lines.findAll { it.startsWith('!unwired-directive ') } == [
                '!unwired-directive auth', '!unwired-directive cached']
    }

    void "with strict false, invalid inert-directives entries still fail the startup"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ALLOW + [
                'micronaut.graphql.tools.strict'          : false,
                'micronaut.graphql.tools.allow.inert-directives': ['cached', 'missing', 'upper']])

        when:
        getGraphQLBean()

        then: 'only the invalid entries fail; @auth is a WARN'
        def e = thrown(BeanInstantiationException)
        e.cause instanceof SchemaBindingException
        e.cause.getCode() == BindingCode.INVALID_INERT_DIRECTIVES
        e.cause.unwiredDirectives == []
        e.cause.invalidInertDirectives == ['missing', 'upper']
        appender.list.findAll { it.level == Level.WARN }*.formattedMessage == [
                '[unwired-directive] micronaut.graphql.tools.strict is false, so the startup goes on:\n  The schema applies directives that ' +
                        'have no wiring: @auth (Filter.name, Query.me, Query.users, Role.ADMIN, User and 1 more).\n' +
                        UNWIRED_MESSAGE.substring(UNWIRED_MESSAGE.indexOf('  Wire each'))]
    }

    void "SchemaDirective.everyElement names the directives a wiring for every element implements"() {
        given:
        startContext(SCHEMA, SPEC_NAME_WIRED, ALLOW)

        when:
        def result = executeQuery('{ me { email } shout }')

        then:
        result.errors.isEmpty()
        result.data == [me: [email: 'me@example.com'], shout: 'SHOUT']
        appender.list.any {
            it.level == Level.INFO && it.formattedMessage == 'SchemaDirective beans wire directives that the ' +
                    'schema does not declare; they are not used: @elsewhere'
        }
    }

    void "checks.unwired-directive: ignore skips the check, warn logs it, fail fails also with strict false"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ALLOW + ['micronaut.graphql.tools.checks.unwired-directive': mode] + extra)

        when:
        Throwable failure = null
        try {
            getGraphQLBean()
        } catch (BeanInstantiationException ex) {
            failure = ex.cause
        }

        then:
        (failure?.getCode() == BindingCode.UNWIRED_DIRECTIVE) == fails
        appender.list.findAll { it.level == Level.WARN }.size() == warnings

        where:
        mode     | extra                                    || fails | warnings
        'ignore' | [:]                                      || false | 0
        'warn'   | [:]                                      || false | 1
        'fail'   | ['micronaut.graphql.tools.strict': false] || true  | 0
    }

    void "the wiring beans are injected into the schema binder, so the DI graph shows them"() {
        given:
        startContext(SCHEMA, SPEC_NAME, ALLOW + ['micronaut.graphql.tools.allow.inert-directives': ['auth', 'cached']])

        when:
        def arguments = applicationContext.getBeanDefinition(Class.forName('io.micronaut.graphql.tools.internal.SchemaBinder')).constructor.arguments.toList()
        def schemaDirectives = arguments.find { it.name == 'schemaDirectives' }
        def directiveWirings = arguments.find { it.name == 'directiveWirings' }

        then:
        schemaDirectives.type == List
        schemaDirectives.typeParameters[0].type == BeanRegistration
        schemaDirectives.typeParameters[0].typeParameters[0].type == SchemaDirective
        directiveWirings.typeParameters[0].typeParameters[0].type == SchemaDirectiveWiring
    }

    private static Logger policyLogger() {
        return (Logger) LoggerFactory.getLogger('io.micronaut.graphql.tools.internal.wiring.GraphQLRuntimeWiringGenerator')
    }

    private static Logger checkLogger() {
        return (Logger) LoggerFactory.getLogger('io.micronaut.graphql.tools.internal.checks.DirectiveWiringCheck')
    }

    static class NoOpWiring implements SchemaDirectiveWiring {
    }

    @Requires(property = 'spec.name', pattern = 'UnwiredDirectivesSpec.*')
    @Factory
    static class DirectiveFactory {
        @Bean
        @Singleton
        SchemaDirective upper() {
            return SchemaDirective.named('upper', new SchemaDirectiveWiringSpec.UpperWiring())
        }
    }

    @Requires(property = 'spec.name', value = SPEC_NAME_WIRED)
    @Factory
    static class WiredFactory {
        @Bean
        @Singleton
        SchemaDirective auth() {
            return SchemaDirective.named('auth', new NoOpWiring())
        }

        @Bean
        @Singleton
        SchemaDirective cachedAndElsewhere() {
            return SchemaDirective.everyElement(['cached', 'elsewhere'], new NoOpWiring())
        }
    }

    @Requires(property = 'spec.name', pattern = 'UnwiredDirectivesSpec(|\\.wired)')
    @Singleton
    @GraphQLRootResolver
    static class Query {
        User me() {
            return new User()
        }

        List<User> users() {
            return [new User()]
        }

        List<String> items(Integer limit) {
            return ['item']
        }

        String old() {
            return 'old'
        }

        String shout() {
            return 'shout'
        }

        Long amount() {
            return 1L
        }
    }

    @GraphQLType
    static class User {
        String email = 'me@example.com'
    }

}
