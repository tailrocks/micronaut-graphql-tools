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
package io.micronaut.graphql.tools.security

import graphql.schema.idl.SchemaParser
import graphql.schema.idl.TypeDefinitionRegistry
import io.micronaut.context.ApplicationContext
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.http.HttpRequest
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.json.JsonMapper
import io.micronaut.runtime.server.EmbeddedServer
import io.micronaut.security.annotation.Secured
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.filters.AuthenticationFetcher
import io.micronaut.security.rules.SecurityRule
import jakarta.annotation.security.DenyAll
import jakarta.annotation.security.PermitAll
import jakarta.annotation.security.RolesAllowed
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.reactivestreams.Publisher
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

import java.lang.annotation.Inherited
import java.lang.annotation.Retention
import java.lang.annotation.RetentionPolicy
import java.net.http.HttpClient
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A resolver method and a route of a controller that carry the same annotations answer the same callers: what a method declares
 * replaces what its class declares.
 */
class MemberRuleSpec extends Specification {

    static final String SDL = 'schema { query: Query mutation: Mutation subscription: Subscription } type Query { noRule: String notInheritedParent: String notInheritedInterface: String notInheritedMethod: String authThenRole: String authThenRolesAllowed: String authThenDeny: String authThenDenyAll: String roleThenAuth: String roleThenAnonymous: String roleThenPermitAll: String denyThenPermitAll: String denyThenRole: String anonymousThenRole: String anonymousThenAuth: String anonymousThenDeny: String permitAllThenRole: String denyAllThenRole: String roleThenOtherRole: String rolesAllowedThenRolesAllowed: String rolesAllowedThenSecured: String roleThenBothRoles: String denyAndAnonymous: String authThenStereotype: String stereotypeThenRole: String roleThenEmpty: String emptyOnly: String classOnly: String methodOnly: String inheritedMethod: String inheritedClassRule: String ownClassOverParentClass: String overriddenWithout: String overriddenWithOther: String interfaceMethod: String interfaceType: String ownMethod: String ownClass: String ownNested: String ownRolesAllowedMethod: String ownRolesAllowedClass: String ownDeny: String ownAuthenticated: String rolesAllowedEmpty: String roleThenRolesAllowedEmpty: String ownInheritedMethod: String ownParentClass: String ownInterfaceMethod: String ownInterfaceType: String ownDataLoader: String contractOverOwnClass: String factoryMade: String thing: Thing any: Anything } type Thing { guarded: String openToAll: String ownGuarded: String bare: String stamp: String } union Anything = Thing type Mutation { change: String ownChange: String bareChange: String } type Subscription { events: String }'

    static final List<String> FIELDS = ['authThenRole', 'authThenRolesAllowed', 'authThenDeny', 'authThenDenyAll', 'roleThenAuth', 'roleThenAnonymous', 'roleThenPermitAll', 'denyThenPermitAll', 'denyThenRole', 'anonymousThenRole', 'anonymousThenAuth', 'anonymousThenDeny', 'permitAllThenRole', 'denyAllThenRole', 'roleThenOtherRole', 'rolesAllowedThenRolesAllowed', 'rolesAllowedThenSecured', 'roleThenBothRoles', 'denyAndAnonymous', 'authThenStereotype', 'stereotypeThenRole', 'roleThenEmpty', 'emptyOnly', 'classOnly', 'methodOnly', 'inheritedMethod', 'inheritedClassRule', 'ownClassOverParentClass', 'overriddenWithout', 'overriddenWithOther', 'interfaceMethod', 'interfaceType', 'ownMethod', 'ownClass', 'ownNested', 'ownRolesAllowedMethod', 'ownRolesAllowedClass', 'ownDeny', 'ownAuthenticated', 'rolesAllowedEmpty', 'roleThenRolesAllowedEmpty', 'ownInheritedMethod', 'ownParentClass', 'ownInterfaceMethod', 'ownInterfaceType', 'ownDataLoader', 'contractOverOwnClass', 'factoryMade']
    static final List<String> CALLERS = ['anonymous', 'USER', 'ADMIN']

    @Shared @AutoCleanup EmbeddedServer server
    @Shared HttpClient client = HttpClient.newHttpClient()

    void setupSpec() {
        TypeDefinitionRegistry registry = new TypeDefinitionRegistry()
        registry.merge(new SchemaParser().parse(SDL))
        def properties = ['spec.name': 'MemberRuleSpec', 'micronaut.server.port': -1,
                          'micronaut.graphql.tools.checks.unbound-resolver-method': 'ignore', // the factory method of MemberResolverFactory
                          'graphql.graphql-ws.enabled': true, 'graphql.graphql-apollo-ws.enabled': true, 'graphql.graphql-apollo-ws.path': '/apollo-ws',
                          'micronaut.security.intercept-url-map': ['/graphql', '/graphql-ws', '/apollo-ws'].collect { [pattern: it, access: ['isAnonymous()']] }]
        server = ApplicationContext.builder(properties, 'test').singletons(registry).start().getBean(EmbeddedServer).start()
    }

    void "the query #field answers #caller as the route does"() {
        expect:
        query("{ $field }", caller) == route(field, caller)

        where:
        [field, caller] << [FIELDS, CALLERS].combinations()
    }

    void "no caller that a route refuses gets a value from a resolver"() {
        expect:
        [FIELDS, CALLERS].combinations().findAll { field, caller -> route(field, caller) != 'ok' && query("{ $field }", caller) == 'ok' } == []
    }

    void "without a rule that the class sees, a route refuses and a field is open: #field"() {
        expect:
        route(field, 'anonymous') == 'UNAUTHENTICATED'
        route(field, 'ADMIN') == 'FORBIDDEN'
        query("{ $field }", 'anonymous') == 'ok'

        where:
        field << ['noRule', 'notInheritedParent', 'notInheritedInterface', 'notInheritedMethod']
    }

    void "a mutation and the fields of a type follow the method for #caller"() {
        expect:
        query('mutation { change }', caller) == change
        query('{ thing { guarded } }', caller) == change
        query('{ thing { openToAll } }', caller) == 'ok'
        query('mutation { ownChange }', caller) == change
        query('{ thing { ownGuarded } }', caller) == change
        query('mutation { bareChange }', caller) == change
        query('{ thing { bare } }', caller) == change
        query('{ thing { stamp } }', caller) == change
        query('{ any { ... on Thing { guarded } } }', caller) == change

        where:
        caller      | change
        'anonymous' | 'UNAUTHENTICATED'
        'USER'      | 'FORBIDDEN'
        'ADMIN'     | 'ok'
    }

    void "a subscription over #protocol follows the method for #caller"() {
        expect:
        subscribe(protocol, caller) == answer

        where:
        protocol               | caller      | answer
        'graphql-transport-ws' | 'anonymous' | 'UNAUTHENTICATED'
        'graphql-transport-ws' | 'USER'      | 'FORBIDDEN'
        'graphql-transport-ws' | 'ADMIN'     | 'ok'
        'graphql-ws'           | 'anonymous' | 'UNAUTHENTICATED'
        'graphql-ws'           | 'USER'      | 'FORBIDDEN'
        'graphql-ws'           | 'ADMIN'     | 'ok'
    }

    private Object parse(String text) {
        server.applicationContext.getBean(JsonMapper).readValue(text, Object)
    }

    private String write(Object value) {
        server.applicationContext.getBean(JsonMapper).writeValueAsString(value)
    }

    private String outcome(String text) {
        def json = parse(text)
        def errors = json instanceof List ? json : json.errors
        errors ? errors[0].extensions?.code ?: errors[0].message : 'ok'
    }

    private HttpResponse<String> send(String path, String body, String caller) {
        def request = java.net.http.HttpRequest.newBuilder(server.URI.resolve(path))
        if (caller != 'anonymous') {
            request.header('X-Caller', caller)
        }
        if (body != null) {
            request.header('Content-Type', 'application/json').POST(java.net.http.HttpRequest.BodyPublishers.ofString(body))
        }
        client.send(request.build(), HttpResponse.BodyHandlers.ofString())
    }

    private String query(String query, String caller) {
        def response = send('/graphql', write([query: query]), caller)
        assert response.statusCode() == 200: response.body()
        outcome(response.body())
    }

    private String route(String field, String caller) {
        def status = send("/route/$field", null, caller).statusCode()
        [200: 'ok', 401: 'UNAUTHENTICATED', 403: 'FORBIDDEN'].getOrDefault(status, "status $status".toString())
    }

    private String subscribe(String protocol, String caller) {
        def messages = new LinkedBlockingQueue<String>()
        def listener = new WebSocket.Listener() {
            StringBuilder text = new StringBuilder()

            @Override
            CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
                text.append(data)
                if (last) {
                    messages.add(text.toString())
                    text = new StringBuilder()
                }
                socket.request(1)
                null
            }
        }
        def apollo = protocol == 'graphql-ws'
        def builder = client.newWebSocketBuilder().subprotocols(protocol)
        if (caller != 'anonymous') {
            builder.header('X-Caller', caller)
        }
        def path = "ws://${server.host}:${server.port}${apollo ? '/apollo-ws' : '/graphql-ws'}"
        def socket = builder.buildAsync(URI.create(path), listener).get(10, TimeUnit.SECONDS)
        try {
            socket.sendText('{"type":"connection_init","payload":{}}', true).get(10, TimeUnit.SECONDS)
            assert messages.poll(10, TimeUnit.SECONDS).contains('connection_ack')
            def start = [id: '1', type: apollo ? 'start' : 'subscribe', payload: [query: 'subscription { events }']]
            socket.sendText(write(start), true).get(10, TimeUnit.SECONDS)
            def message = parse(messages.poll(10, TimeUnit.SECONDS))
            while (message.type == 'ka') {
                message = parse(messages.poll(10, TimeUnit.SECONDS))
            }
            def payload = message.payload
            def errors = payload instanceof List ? payload : payload?.errors
            errors ? errors[0].extensions?.code ?: errors[0].message : message.type in ['next', 'data'] ? 'ok' : message.toString()
        } finally {
            socket.abort()
        }
    }
}

@Retention(RetentionPolicy.RUNTIME)
@Secured('ADMIN')
@interface AdminRule {
}

@Retention(RetentionPolicy.RUNTIME)
@AdminRule
@interface NestedAdminRule {
}

@Retention(RetentionPolicy.RUNTIME)
@Inherited
@Secured('ADMIN')
@interface InheritedAdminRule {
}

@Retention(RetentionPolicy.RUNTIME)
@RolesAllowed('ADMIN')
@interface AdminRolesAllowedRule {
}

@Retention(RetentionPolicy.RUNTIME)
@Secured(SecurityRule.DENY_ALL)
@interface NobodyRule {
}

@Retention(RetentionPolicy.RUNTIME)
@Secured(SecurityRule.IS_AUTHENTICATED)
@interface SignedInRule {
}

// the same rule with none on the class
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberBareChangeResolver {

    @AdminRule
    String bareChange() {
        'changed'
    }
}

@GraphQLTypeResolver(Thing)
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberBareThingFields {

    @AdminRule
    String bare(Thing thing) {
        'bare'
    }
}

@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRuleCallers implements AuthenticationFetcher<HttpRequest<?>> {

    @Override
    Publisher<Authentication> fetchAuthentication(HttpRequest<?> request) {
        Mono.justOrEmpty(request.headers.get('X-Caller')).map { Authentication.build('caller', [it]) }
    }
}

interface Anything {
}

@GraphQLType(name = 'Thing')
class Thing implements Anything {
    @AdminRule
    String getStamp() {
        'stamp'
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberChangeResolver {

    @Secured('ADMIN')
    String change() {
        'changed'
    }

    Thing thing() {
        new Thing()
    }

    Anything any() {
        new Thing()
    }

    @AdminRule
    String ownChange() {
        'changed'
    }

    @Secured('ADMIN')
    Publisher<String> events() {
        Flux.just('event')
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@GraphQLTypeResolver(Thing)
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberThingFields {

    @Secured('ADMIN')
    String guarded(Thing thing) {
        'guarded'
    }

    String openToAll(Thing thing) {
        'open'
    }

    @AdminRule
    String ownGuarded(Thing thing) {
        'guarded'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenRoleResolver {
    @Secured('ADMIN')
    String authThenRole() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenRolesAllowedResolver {
    @RolesAllowed('ADMIN')
    String authThenRolesAllowed() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenDenyResolver {
    @Secured(SecurityRule.DENY_ALL)
    String authThenDeny() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenDenyAllResolver {
    @DenyAll
    String authThenDenyAll() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenAuthResolver {
    @Secured(SecurityRule.IS_AUTHENTICATED)
    String roleThenAuth() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenAnonymousResolver {
    @Secured(SecurityRule.IS_ANONYMOUS)
    String roleThenAnonymous() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenPermitAllResolver {
    @PermitAll
    String roleThenPermitAll() {
        'ok'
    }
}

@Secured(SecurityRule.DENY_ALL)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyThenPermitAllResolver {
    @PermitAll
    String denyThenPermitAll() {
        'ok'
    }
}

@Secured(SecurityRule.DENY_ALL)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyThenRoleResolver {
    @Secured('ADMIN')
    String denyThenRole() {
        'ok'
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAnonymousThenRoleResolver {
    @Secured('ADMIN')
    String anonymousThenRole() {
        'ok'
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAnonymousThenAuthResolver {
    @Secured(SecurityRule.IS_AUTHENTICATED)
    String anonymousThenAuth() {
        'ok'
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAnonymousThenDenyResolver {
    @Secured(SecurityRule.DENY_ALL)
    String anonymousThenDeny() {
        'ok'
    }
}

@PermitAll
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberPermitAllThenRoleResolver {
    @Secured('ADMIN')
    String permitAllThenRole() {
        'ok'
    }
}

@DenyAll
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyAllThenRoleResolver {
    @Secured('ADMIN')
    String denyAllThenRole() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenOtherRoleResolver {
    @Secured('USER')
    String roleThenOtherRole() {
        'ok'
    }
}

@RolesAllowed('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRolesAllowedThenRolesAllowedResolver {
    @RolesAllowed('USER')
    String rolesAllowedThenRolesAllowed() {
        'ok'
    }
}

@RolesAllowed('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRolesAllowedThenSecuredResolver {
    @Secured('USER')
    String rolesAllowedThenSecured() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenBothRolesResolver {
    @Secured(['ADMIN', 'USER'])
    String roleThenBothRoles() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyAndAnonymousResolver {
    @Secured([SecurityRule.DENY_ALL, SecurityRule.IS_ANONYMOUS])
    String denyAndAnonymous() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenStereotypeResolver {
    @AdminRule
    String authThenStereotype() {
        'ok'
    }
}

@AdminRule
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberStereotypeThenRoleResolver {
    @Secured('USER')
    String stereotypeThenRole() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenEmptyResolver {
    @Secured([])
    String roleThenEmpty() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberEmptyOnlyResolver {
    @Secured([])
    String emptyOnly() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberClassOnlyResolver {
    String classOnly() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberMethodOnlyResolver {
    @Secured('ADMIN')
    String methodOnly() {
        'ok'
    }
}

abstract class MemberInheritedMethodResolverBase {
    @Secured('ADMIN')
    String inheritedMethod() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInheritedMethodResolver extends MemberInheritedMethodResolverBase {
}

@Secured('ADMIN')
abstract class MemberInheritedClassRuleResolverBase {
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInheritedClassRuleResolver extends MemberInheritedClassRuleResolverBase {
    String inheritedClassRule() {
        'ok'
    }
}

@Secured('ADMIN')
abstract class MemberOwnClassOverParentClassResolverBase {
}

@Secured('USER')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnClassOverParentClassResolver extends MemberOwnClassOverParentClassResolverBase {
    String ownClassOverParentClass() {
        'ok'
    }
}

abstract class MemberOverriddenWithoutResolverBase {
    @Secured('ADMIN')
    String overriddenWithout() {
        'base'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOverriddenWithoutResolver extends MemberOverriddenWithoutResolverBase {
    @Override
    String overriddenWithout() {
        'ok'
    }
}

abstract class MemberOverriddenWithOtherResolverBase {
    @Secured('ADMIN')
    String overriddenWithOther() {
        'base'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOverriddenWithOtherResolver extends MemberOverriddenWithOtherResolverBase {
    @Override
    @Secured('USER')
    String overriddenWithOther() {
        'ok'
    }
}

interface MemberInterfaceMethodResolverBase {
    @Secured('ADMIN')
    String interfaceMethod()
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInterfaceMethodResolver implements MemberInterfaceMethodResolverBase {
    @Override
    String interfaceMethod() {
        'ok'
    }
}

@Secured('ADMIN')
interface MemberInterfaceTypeResolverBase {
    String interfaceType()
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInterfaceTypeResolver implements MemberInterfaceTypeResolverBase {
    @Override
    String interfaceType() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/authThenRole')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenRoleRoute {
    @Secured('ADMIN')
    @Get(produces = 'text/plain')
    String authThenRole() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/authThenRolesAllowed')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenRolesAllowedRoute {
    @RolesAllowed('ADMIN')
    @Get(produces = 'text/plain')
    String authThenRolesAllowed() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/authThenDeny')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenDenyRoute {
    @Secured(SecurityRule.DENY_ALL)
    @Get(produces = 'text/plain')
    String authThenDeny() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/authThenDenyAll')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenDenyAllRoute {
    @DenyAll
    @Get(produces = 'text/plain')
    String authThenDenyAll() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/roleThenAuth')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenAuthRoute {
    @Secured(SecurityRule.IS_AUTHENTICATED)
    @Get(produces = 'text/plain')
    String roleThenAuth() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/roleThenAnonymous')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenAnonymousRoute {
    @Secured(SecurityRule.IS_ANONYMOUS)
    @Get(produces = 'text/plain')
    String roleThenAnonymous() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/roleThenPermitAll')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenPermitAllRoute {
    @PermitAll
    @Get(produces = 'text/plain')
    String roleThenPermitAll() {
        'ok'
    }
}

@Secured(SecurityRule.DENY_ALL)
@Controller('/route/denyThenPermitAll')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyThenPermitAllRoute {
    @PermitAll
    @Get(produces = 'text/plain')
    String denyThenPermitAll() {
        'ok'
    }
}

@Secured(SecurityRule.DENY_ALL)
@Controller('/route/denyThenRole')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyThenRoleRoute {
    @Secured('ADMIN')
    @Get(produces = 'text/plain')
    String denyThenRole() {
        'ok'
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@Controller('/route/anonymousThenRole')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAnonymousThenRoleRoute {
    @Secured('ADMIN')
    @Get(produces = 'text/plain')
    String anonymousThenRole() {
        'ok'
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@Controller('/route/anonymousThenAuth')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAnonymousThenAuthRoute {
    @Secured(SecurityRule.IS_AUTHENTICATED)
    @Get(produces = 'text/plain')
    String anonymousThenAuth() {
        'ok'
    }
}

@Secured(SecurityRule.IS_ANONYMOUS)
@Controller('/route/anonymousThenDeny')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAnonymousThenDenyRoute {
    @Secured(SecurityRule.DENY_ALL)
    @Get(produces = 'text/plain')
    String anonymousThenDeny() {
        'ok'
    }
}

@PermitAll
@Controller('/route/permitAllThenRole')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberPermitAllThenRoleRoute {
    @Secured('ADMIN')
    @Get(produces = 'text/plain')
    String permitAllThenRole() {
        'ok'
    }
}

@DenyAll
@Controller('/route/denyAllThenRole')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyAllThenRoleRoute {
    @Secured('ADMIN')
    @Get(produces = 'text/plain')
    String denyAllThenRole() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/roleThenOtherRole')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenOtherRoleRoute {
    @Secured('USER')
    @Get(produces = 'text/plain')
    String roleThenOtherRole() {
        'ok'
    }
}

@RolesAllowed('ADMIN')
@Controller('/route/rolesAllowedThenRolesAllowed')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRolesAllowedThenRolesAllowedRoute {
    @RolesAllowed('USER')
    @Get(produces = 'text/plain')
    String rolesAllowedThenRolesAllowed() {
        'ok'
    }
}

@RolesAllowed('ADMIN')
@Controller('/route/rolesAllowedThenSecured')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRolesAllowedThenSecuredRoute {
    @Secured('USER')
    @Get(produces = 'text/plain')
    String rolesAllowedThenSecured() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/roleThenBothRoles')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenBothRolesRoute {
    @Secured(['ADMIN', 'USER'])
    @Get(produces = 'text/plain')
    String roleThenBothRoles() {
        'ok'
    }
}

@Controller('/route/denyAndAnonymous')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberDenyAndAnonymousRoute {
    @Secured([SecurityRule.DENY_ALL, SecurityRule.IS_ANONYMOUS])
    @Get(produces = 'text/plain')
    String denyAndAnonymous() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/authThenStereotype')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberAuthThenStereotypeRoute {
    @AdminRule
    @Get(produces = 'text/plain')
    String authThenStereotype() {
        'ok'
    }
}

@AdminRule
@Controller('/route/stereotypeThenRole')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberStereotypeThenRoleRoute {
    @Secured('USER')
    @Get(produces = 'text/plain')
    String stereotypeThenRole() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/roleThenEmpty')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenEmptyRoute {
    @Secured([])
    @Get(produces = 'text/plain')
    String roleThenEmpty() {
        'ok'
    }
}

@Controller('/route/emptyOnly')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberEmptyOnlyRoute {
    @Secured([])
    @Get(produces = 'text/plain')
    String emptyOnly() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/classOnly')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberClassOnlyRoute {
    @Get(produces = 'text/plain')
    String classOnly() {
        'ok'
    }
}

@Controller('/route/methodOnly')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberMethodOnlyRoute {
    @Secured('ADMIN')
    @Get(produces = 'text/plain')
    String methodOnly() {
        'ok'
    }
}

abstract class MemberInheritedMethodRouteBase {
    @Secured('ADMIN')
    @Get(produces = 'text/plain')
    String inheritedMethod() {
        'ok'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/inheritedMethod')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInheritedMethodRoute extends MemberInheritedMethodRouteBase {
}

@Secured('ADMIN')
abstract class MemberInheritedClassRuleRouteBase {
}

@Controller('/route/inheritedClassRule')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInheritedClassRuleRoute extends MemberInheritedClassRuleRouteBase {
    @Get(produces = 'text/plain')
    String inheritedClassRule() {
        'ok'
    }
}

@Secured('ADMIN')
abstract class MemberOwnClassOverParentClassRouteBase {
}

@Secured('USER')
@Controller('/route/ownClassOverParentClass')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnClassOverParentClassRoute extends MemberOwnClassOverParentClassRouteBase {
    @Get(produces = 'text/plain')
    String ownClassOverParentClass() {
        'ok'
    }
}

abstract class MemberOverriddenWithoutRouteBase {
    @Secured('ADMIN')
    String overriddenWithout() {
        'base'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/overriddenWithout')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOverriddenWithoutRoute extends MemberOverriddenWithoutRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String overriddenWithout() {
        'ok'
    }
}

abstract class MemberOverriddenWithOtherRouteBase {
    @Secured('ADMIN')
    String overriddenWithOther() {
        'base'
    }
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/overriddenWithOther')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOverriddenWithOtherRoute extends MemberOverriddenWithOtherRouteBase {
    @Override
    @Secured('USER')
    @Get(produces = 'text/plain')
    String overriddenWithOther() {
        'ok'
    }
}

interface MemberInterfaceMethodRouteBase {
    @Secured('ADMIN')
    String interfaceMethod()
}

@Secured(SecurityRule.IS_AUTHENTICATED)
@Controller('/route/interfaceMethod')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInterfaceMethodRoute implements MemberInterfaceMethodRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String interfaceMethod() {
        'ok'
    }
}

@Secured('ADMIN')
interface MemberInterfaceTypeRouteBase {
    String interfaceType()
}

@Controller('/route/interfaceType')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberInterfaceTypeRoute implements MemberInterfaceTypeRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String interfaceType() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnMethodResolver {
    @AdminRule
    String ownMethod() {
        'ok'
    }
}

@Controller('/route/ownMethod')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnMethodRoute {
    @AdminRule
    @Get(produces = 'text/plain')
    String ownMethod() {
        'ok'
    }
}

@AdminRule
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnClassResolver {
    String ownClass() {
        'ok'
    }
}

@AdminRule
@Controller('/route/ownClass')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnClassRoute {
    @Get(produces = 'text/plain')
    String ownClass() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnNestedResolver {
    @NestedAdminRule
    String ownNested() {
        'ok'
    }
}

@Controller('/route/ownNested')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnNestedRoute {
    @NestedAdminRule
    @Get(produces = 'text/plain')
    String ownNested() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnRolesAllowedMethodResolver {
    @AdminRolesAllowedRule
    String ownRolesAllowedMethod() {
        'ok'
    }
}

@Controller('/route/ownRolesAllowedMethod')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnRolesAllowedMethodRoute {
    @AdminRolesAllowedRule
    @Get(produces = 'text/plain')
    String ownRolesAllowedMethod() {
        'ok'
    }
}

@AdminRolesAllowedRule
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnRolesAllowedClassResolver {
    String ownRolesAllowedClass() {
        'ok'
    }
}

@AdminRolesAllowedRule
@Controller('/route/ownRolesAllowedClass')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnRolesAllowedClassRoute {
    @Get(produces = 'text/plain')
    String ownRolesAllowedClass() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnDenyResolver {
    @NobodyRule
    String ownDeny() {
        'ok'
    }
}

@Controller('/route/ownDeny')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnDenyRoute {
    @NobodyRule
    @Get(produces = 'text/plain')
    String ownDeny() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnAuthenticatedResolver {
    @SignedInRule
    String ownAuthenticated() {
        'ok'
    }
}

@Controller('/route/ownAuthenticated')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnAuthenticatedRoute {
    @SignedInRule
    @Get(produces = 'text/plain')
    String ownAuthenticated() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRolesAllowedEmptyResolver {
    @RolesAllowed([])
    String rolesAllowedEmpty() {
        'ok'
    }
}

@Controller('/route/rolesAllowedEmpty')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRolesAllowedEmptyRoute {
    @RolesAllowed([])
    @Get(produces = 'text/plain')
    String rolesAllowedEmpty() {
        'ok'
    }
}

@Secured('ADMIN')
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenRolesAllowedEmptyResolver {
    @RolesAllowed([])
    String roleThenRolesAllowedEmpty() {
        'ok'
    }
}

@Secured('ADMIN')
@Controller('/route/roleThenRolesAllowedEmpty')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberRoleThenRolesAllowedEmptyRoute {
    @RolesAllowed([])
    @Get(produces = 'text/plain')
    String roleThenRolesAllowedEmpty() {
        'ok'
    }
}

abstract class MemberOwnInheritedMethodResolverBase {
    @AdminRule
    String ownInheritedMethod() {
        'ok'
    }
}

abstract class MemberOwnInheritedMethodRouteBase {
    @AdminRule
    @Get(produces = 'text/plain')
    String ownInheritedMethod() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnInheritedMethodResolver extends MemberOwnInheritedMethodResolverBase {
}

@Controller('/route/ownInheritedMethod')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnInheritedMethodRoute extends MemberOwnInheritedMethodRouteBase {
}

@InheritedAdminRule
abstract class MemberOwnParentClassResolverBase {
    String ownParentClass() {
        'ok'
    }
}

@InheritedAdminRule
abstract class MemberOwnParentClassRouteBase {
    String ownParentClass() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnParentClassResolver extends MemberOwnParentClassResolverBase {
}

@Controller('/route/ownParentClass')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnParentClassRoute extends MemberOwnParentClassRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String ownParentClass() {
        super.ownParentClass()
    }
}

interface MemberOwnInterfaceMethodResolverBase {
    @InheritedAdminRule
    String ownInterfaceMethod()
}

interface MemberOwnInterfaceMethodRouteBase {
    @InheritedAdminRule
    String ownInterfaceMethod()
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnInterfaceMethodResolver implements MemberOwnInterfaceMethodResolverBase {
    @Override
    String ownInterfaceMethod() {
        'ok'
    }
}

@Controller('/route/ownInterfaceMethod')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnInterfaceMethodRoute implements MemberOwnInterfaceMethodRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String ownInterfaceMethod() {
        'ok'
    }
}

@InheritedAdminRule
interface MemberOwnInterfaceTypeResolverBase {
    String ownInterfaceType()
}

@InheritedAdminRule
interface MemberOwnInterfaceTypeRouteBase {
    String ownInterfaceType()
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnInterfaceTypeResolver implements MemberOwnInterfaceTypeResolverBase {
    @Override
    String ownInterfaceType() {
        'ok'
    }
}

@Controller('/route/ownInterfaceType')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnInterfaceTypeRoute implements MemberOwnInterfaceTypeRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String ownInterfaceType() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnDataLoaderResolver {
    @AdminRule
    CompletionStage<String> ownDataLoader(DataLoader<Long, String> loader) {
        loader.load(1L)
    }
}

@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberLoader implements BatchLoader<Long, String> {
    @Override
    CompletionStage<List<String>> load(List<Long> keys) {
        CompletableFuture.completedFuture(keys.collect { 'ok' })
    }
}

@Controller('/route/ownDataLoader')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberOwnDataLoaderRoute {
    @AdminRule
    @Get(produces = 'text/plain')
    String ownDataLoader() {
        'ok'
    }
}

interface MemberContractOverOwnClassResolverContract {
    @Secured('USER')
    String contractOverOwnClass()
}

@AdminRule
@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberContractOverOwnClassResolver implements MemberContractOverOwnClassResolverContract {
    @Override
    String contractOverOwnClass() {
        'ok'
    }
}

interface MemberContractOverOwnClassRouteContract {
    @Secured('USER')
    String contractOverOwnClass()
}

@AdminRule
@Controller('/route/contractOverOwnClass')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberContractOverOwnClassRoute implements MemberContractOverOwnClassRouteContract {
    @Override
    @Get(produces = 'text/plain')
    String contractOverOwnClass() {
        'ok'
    }
}

@GraphQLRootResolver
class MemberFactoryMadeResolver {
    @AdminRule
    String factoryMade() {
        'ok'
    }
}

@Factory
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberResolverFactory {
    @Singleton
    MemberFactoryMadeResolver factoryMadeResolver() {
        new MemberFactoryMadeResolver()
    }
}

@Controller('/route/factoryMade')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberFactoryMadeRoute {
    @AdminRule
    @Get(produces = 'text/plain')
    String factoryMade() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNoRuleResolver {
    String noRule() {
        'ok'
    }
}

@Controller('/route/noRule')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNoRuleRoute {
    @Get(produces = 'text/plain')
    String noRule() {
        'ok'
    }
}

@AdminRule
abstract class MemberNotInheritedParentResolverBase {
    String notInheritedParent() {
        'ok'
    }
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNotInheritedParentResolver extends MemberNotInheritedParentResolverBase {
    @Override
    String notInheritedParent() {
        'ok'
    }
}

@AdminRule
abstract class MemberNotInheritedParentRouteBase {
    String notInheritedParent() {
        'ok'
    }
}

@Controller('/route/notInheritedParent')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNotInheritedParentRoute extends MemberNotInheritedParentRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String notInheritedParent() {
        'ok'
    }
}

@AdminRule
interface MemberNotInheritedInterfaceResolverBase {
    String notInheritedInterface()
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNotInheritedInterfaceResolver implements MemberNotInheritedInterfaceResolverBase {
    @Override
    String notInheritedInterface() {
        'ok'
    }
}

@AdminRule
interface MemberNotInheritedInterfaceRouteBase {
    String notInheritedInterface()
}

@Controller('/route/notInheritedInterface')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNotInheritedInterfaceRoute implements MemberNotInheritedInterfaceRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String notInheritedInterface() {
        'ok'
    }
}

interface MemberNotInheritedMethodResolverBase {
    @AdminRule
    String notInheritedMethod()
}

@GraphQLRootResolver
@Singleton
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNotInheritedMethodResolver implements MemberNotInheritedMethodResolverBase {
    @Override
    String notInheritedMethod() {
        'ok'
    }
}

interface MemberNotInheritedMethodRouteBase {
    @AdminRule
    String notInheritedMethod()
}

@Controller('/route/notInheritedMethod')
@Requires(property = 'spec.name', value = 'MemberRuleSpec')
class MemberNotInheritedMethodRoute implements MemberNotInheritedMethodRouteBase {
    @Override
    @Get(produces = 'text/plain')
    String notInheritedMethod() {
        'ok'
    }
}
