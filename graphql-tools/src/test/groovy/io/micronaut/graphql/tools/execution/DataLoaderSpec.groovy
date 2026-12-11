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
package io.micronaut.graphql.tools.execution

import graphql.ExecutionInput
import graphql.ExecutionResult
import graphql.GraphQL
import graphql.GraphQLContext
import graphql.execution.instrumentation.InstrumentationState
import graphql.execution.instrumentation.SimplePerformantInstrumentation
import graphql.execution.instrumentation.parameters.InstrumentationFieldFetchParameters
import graphql.schema.DataFetcher
import io.micronaut.graphql.tools.customizer.GraphQLBuilderCustomizer
import graphql.schema.DataFetchingEnvironment
import io.micronaut.configuration.graphql.DefaultGraphQLExecutionInputCustomizer
import io.micronaut.configuration.graphql.DefaultGraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLExecutionInputCustomizer
import io.micronaut.configuration.graphql.GraphQLInvocation
import io.micronaut.configuration.graphql.GraphQLInvocationData
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Primary
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Order
import io.micronaut.core.propagation.PropagatedContext
import io.micronaut.core.propagation.PropagatedContextElement
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.internal.execution.LibraryGraphQLInvocation
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.binding.BindingCode
import io.micronaut.graphql.tools.exceptions.SchemaBindingException
import io.micronaut.graphql.tools.execution.DataLoaderKey
import io.micronaut.graphql.tools.execution.GraphQLContextContributor
import io.micronaut.graphql.tools.execution.GraphQLExecutionRequest
import io.micronaut.graphql.tools.internal.execution.LazyDataLoaderRegistry
import io.micronaut.http.HttpRequest
import io.micronaut.http.MutableHttpResponse
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.BatchLoaderEnvironment
import org.dataloader.BatchLoaderWithContext
import org.dataloader.DataLoader
import org.dataloader.DataLoaderFactory
import org.dataloader.DataLoaderRegistry
import org.dataloader.MappedBatchLoader
import org.dataloader.MappedBatchLoaderWithContext
import org.intellij.lang.annotations.Language
import org.reactivestreams.Publisher
import reactor.core.publisher.Mono

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** The batch loader beans, the lazy registry of each execution and the typed DataLoader parameters. */
class DataLoaderSpec extends AbstractSpec {

    static final String SPEC = 'DataLoaderSpec'
    static final String LOADED = SPEC + '(\\.(concurrent|replaced|merged))?'

    static final AtomicInteger BOOK_BATCHES = new AtomicInteger()
    static final List<Set<String>> BOOK_KEYS = Collections.synchronizedList([])
    static final AtomicInteger CONTRIBUTED_BATCHES = new AtomicInteger()
    static final AtomicInteger EDITION_BATCHES = new AtomicInteger()
    static final List<Object> MARKERS = Collections.synchronizedList([])
    static final List<DataLoaderRegistry> REGISTRIES = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  authors(count: Int!): [Author!]!
  loaders: [String!]!
  contextual: String
}

type Author {
  id: ID!
  book: String
  bookByName: String
  edition: String
  titled(prefix: String!): String
}
"""

    void setup() {
        BOOK_BATCHES.set(0)
        CONTRIBUTED_BATCHES.set(0)
        EDITION_BATCHES.set(0)
        BOOK_KEYS.clear()
        MARKERS.clear()
        REGISTRIES.clear()
    }

    private ExecutionResult run(String query) {
        Mono.from(applicationContext.getBean(GraphQLInvocation).invoke(new GraphQLInvocationData(query, null, [:]), null, null)).block()
    }

    void "a list of 50 parents with a typed DataLoader parameter issues one batch call"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = run('{ authors(count: 50) { id book } }')

        then:
        result.errors.isEmpty()
        result.data.authors.size() == 50
        result.data.authors.every { it.book == 'book-' + it.id }
        BOOK_BATCHES.get() == 1
        BOOK_KEYS[0].size() == 50
    }

    void "a DataLoader parameter binds at any position, and the other parameters still bind by name"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = run('{ authors(count: 3) { id titled(prefix: "Dr. ") } }')

        then:
        result.errors.isEmpty()
        result.data.authors*.titled == ['Dr. book-0', 'Dr. book-1', 'Dr. book-2']
        BOOK_BATCHES.get() == 1
    }

    void "the loader of a name lookup and of a typed parameter is one loader, so one batch serves both"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = run('{ authors(count: 4) { id book bookByName } }')

        then:
        result.errors.isEmpty()
        result.data.authors.every { it.book == it.bookByName }
        BOOK_BATCHES.get() == 1
        BOOK_KEYS[0].size() == 4
    }

    void "a loader that is never used is never created, and the registry lists only created loaders"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def none = run('{ loaders }')

        then:
        none.errors.isEmpty()
        none.data.loaders == []

        when:
        def one = run('{ authors(count: 1) { book } loaders }')

        then:
        one.errors.isEmpty()
        one.data.loaders == ['bookLoader']
    }

    void "a loader bean is named by its @Named qualifier, else by its simple class name with a lower-case first letter"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        def result = run('{ authors(count: 1) { book } contextual loaders }')

        then:
        result.errors.isEmpty()
        result.data.loaders.sort() == ['bookLoader', 'contextual']
    }

    void "two executions never share a loader or its cache, also when they run at the same time"() {
        given:
        startContext(SCHEMA, SPEC + '.concurrent')
        def threads = (1..2).collect { n ->
            Thread.start { run('{ authors(count: 2) { book } }') }
        }

        when:
        threads*.join(10_000)

        then:
        BOOK_BATCHES.get() == 2
        BOOK_KEYS.every { it.size() == 2 }
        registries().size() == 2
        registries().every { it instanceof LazyDataLoaderRegistry }
    }

    void "the second request does not see the cache of the first"() {
        given:
        startContext(SCHEMA, SPEC)

        when:
        run('{ authors(count: 2) { book } }')
        run('{ authors(count: 2) { book } }')

        then:
        BOOK_BATCHES.get() == 2
    }

    void "a batch function sees the propagated context of the execution when it is dispatched on another thread"() {
        given:
        startContext(SCHEMA, SPEC + '.concurrent')
        def marker = new Marker('request-1')

        when:
        def scope = PropagatedContext.getOrEmpty().plus(marker).propagate()
        try {
            run('{ contextual }')
        } finally {
            scope.close()
        }

        then:
        MARKERS == [marker]

        when: 'the loader of that execution is used again later, from a thread that holds no context'
        MARKERS.clear()
        def registry = REGISTRIES.last()
        assert PropagatedContext.getOrEmpty().findAll(Marker).count() == 0
        DataLoader<Long, String> loader = registry.getDataLoader('contextual')
        def future = loader.load(7L)
        loader.dispatch()
        future.get(5, TimeUnit.SECONDS)

        then: 'the wrapper installed the context that the execution captured'
        MARKERS == [marker]
    }

    void "the four loader kinds all batch: batch, with context, mapped and mapped with context"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ contextual }')
        DataLoaderRegistry registry = REGISTRIES.last()

        when:
        DataLoader<String, String> mapped = registry.getDataLoader('bookLoader')
        DataLoader<Long, String> withContext = registry.getDataLoader('contextual')
        DataLoader<Integer, Double> batch = registry.getDataLoader('nameLoader')
        DataLoader<Float, Float> mappedWithContext = registry.getDataLoader('unusedLoader')
        def futures = [mapped.load('a'), withContext.load(2L), batch.load(3), mappedWithContext.load(4f)]
        registry.dispatchAll()

        then:
        futures[0].get(5, TimeUnit.SECONDS) == 'book-a'
        futures[1].get(5, TimeUnit.SECONDS) == 'context-2'
        futures[2].get(5, TimeUnit.SECONDS) == 3d
        futures[3].get(5, TimeUnit.SECONDS) == 4f
        registry.keys.sort() == ['bookLoader', 'contextual', 'nameLoader', 'unusedLoader']
    }

    void "a by-name lookup of an unknown loader fails with the requested name and the names that exist"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ contextual }')
        DataLoaderRegistry registry = REGISTRIES.last()

        when:
        registry.getDataLoader('bookLoaders')

        then:
        IllegalArgumentException e = thrown()
        e.message.startsWith("No DataLoader is named 'bookLoaders'. The loaders that exist are: bookLoader, contextual, nameLoader, unusedLoader.")

        and: 'a known name still returns its loader, and computeIfAbsent still creates a missing one'
        registry.getDataLoader('bookLoader') != null
        registry.computeIfAbsent('extra') { DataLoaderFactory.newDataLoader({ keys -> java.util.concurrent.CompletableFuture.completedFuture(keys) } as BatchLoader<String, String>) } != null
    }

    void "a handle built from the class of a loader bean returns the loader that its name returns, for every kind of batch loader"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ contextual }')
        DataLoaderRegistry registry = REGISTRIES.last()

        expect:
        DataLoaderKey.ofMapped(BookLoader).get(registry).is(registry.getDataLoader('bookLoader'))
        DataLoaderKey.ofBatchWithContext(ContextualLoader).get(registry).is(registry.getDataLoader('contextual'))
        DataLoaderKey.ofBatch(NameLoader).get(registry).is(registry.getDataLoader('nameLoader'))
        DataLoaderKey.ofMappedWithContext(UnusedLoader).get(registry).is(registry.getDataLoader('unusedLoader'))
        DataLoaderKey.ofMapped(BookLoader) == DataLoaderKey.ofMapped(BookLoader)
    }

    void "a handle of a class that is no loader bean fails with the class and the names that exist, and never returns null"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ contextual }')
        DataLoaderRegistry registry = REGISTRIES.last()

        when:
        DataLoaderKey.ofBatch(NotABean).get(registry)

        then:
        IllegalArgumentException e = thrown()
        e.message.startsWith("No batch loader bean of ${NotABean.name} exists, so its DataLoaderKey has no loader. The batch loader beans are: ")
        e.message.contains('bookLoader (')
    }

    void "two beans of one loader class make the handle of the class ambiguous, and both stay reachable by name"() {
        given:
        startContext(SCHEMA2, SPEC + '.twin')
        run('{ hello(prefix: "a") }')
        DataLoaderRegistry registry = REGISTRIES.last()

        when:
        DataLoaderKey.ofBatch(TwinLoader).get(registry)

        then:
        IllegalArgumentException e = thrown()
        e.message.contains(TwinLoader.name)
        e.message.contains('left')
        e.message.contains('right')
        e.message.contains('look the loader up by its name')

        and:
        registry.getDataLoader('left') != null
        registry.getDataLoader('right') != null
        !registry.getDataLoader('left').is(registry.getDataLoader('right'))
    }

    void "a handle made by the factory of another interface than the bean is served as is rejected with both interfaces named"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ contextual }')
        DataLoaderRegistry registry = REGISTRIES.last()

        when:
        DataLoaderKey.ofBatch((Class) BookLoader).get(registry)

        then:
        IllegalArgumentException e = thrown()
        e.message.contains('is for BatchLoader, but the bean is served as MappedBatchLoader')
        e.message.contains(BookLoader.name)

        when:
        DataLoaderKey.ofMapped((Class) NameLoader).get(registry)

        then:
        e = thrown()
        e.message.contains('is for MappedBatchLoader, but the bean is served as BatchLoader')

        and: 'the factory of the right interface still works'
        DataLoaderKey.ofMapped(BookLoader).get(registry).is(registry.getDataLoader('bookLoader'))
        DataLoaderKey.ofBatch(NameLoader).get(registry).is(registry.getDataLoader('nameLoader'))
    }

    void "a bean that implements BatchLoader and MappedBatchLoader is served as the mapped loader"() {
        given:
        startContext(SCHEMA2, SPEC + '.both')
        run('{ hello(prefix: "a") }')
        DataLoaderRegistry registry = REGISTRIES.last()

        expect:
        DataLoaderKey.ofMapped(BothLoader).get(registry).is(registry.getDataLoader('bothLoader'))

        when:
        DataLoaderKey.ofBatch(BothLoader).get(registry)

        then:
        IllegalArgumentException e = thrown()
        e.message.contains('is for BatchLoader, but the bean is served as MappedBatchLoader')
    }

    void "in an application with no loader bean and no contributor a handle throws IllegalArgumentException with the fix"() {
        given:
        startContext(SCHEMA2, SPEC + '.none')
        run('{ hello(prefix: "a") }')
        DataLoaderRegistry registry = REGISTRIES.last()

        when:
        DataLoaderKey.ofBatch(NotABean).get(registry)

        then:
        IllegalArgumentException e = thrown()
        e.getClass() == IllegalArgumentException
        e.message == "No data loaders are registered for this execution, so the DataLoaderKey of ${NotABean.name} has no loader to return. The library creates the registry of an execution only when the application has a batch loader bean or a GraphQLContextContributor. Fix: declare ${NotABean.name} as a batch loader bean (for example @Singleton), or add a GraphQLContextContributor that registers its loader."
    }

    void "a handle cannot be resolved in a registry that is not the registry of the library, with IllegalArgumentException"() {
        when:
        DataLoaderKey.ofBatch(NameLoader).get(new DataLoaderRegistry())

        then:
        IllegalArgumentException e = thrown()
        e.getClass() == IllegalArgumentException
        e.message.contains(NameLoader.name)
        e.message.contains('No data loaders are registered for this execution')
    }

    void "application code cannot register a loader under a name a loader bean serves, created or not, and the bean loader stays"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()
        DataLoader<String, String> beanLoader = registry.getDataLoader('bookLoader')
        DataLoader<String, String> other = newLoader()
        def keysBefore = registry.keys

        when: 'the bean loader of the name was created by the execution'
        registry.register('bookLoader', other)

        then: 'the error names the loader and its bean'
        IllegalArgumentException created = thrown()
        created.message.contains("'bookLoader'")
        created.message.contains(BookLoader.name)

        when: 'the bean loader of the name was never created in this execution'
        registry.register('unusedLoader', other)

        then:
        IllegalArgumentException unused = thrown()
        unused.message.contains("'unusedLoader'")

        and: 'a lookup by name still returns the bean loader, and the registry holds no other loader'
        registry.getDataLoader('bookLoader').is(beanLoader)
        registry.keys == keysBefore
        !registry.dataLoaders.contains(other)
    }

    void "registerAndGet rejects a name a loader bean serves"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()

        expect: 'the method belongs to the library registry, so it is called on every java-dataloader leg'
        rejects { registry.registerAndGet('bookLoader', newLoader()) }
    }

    void "application code registers a loader under a name no loader bean uses"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()
        DataLoader<String, String> own = newLoader()

        when:
        def returned = registry.register('ownLoader', own)

        then:
        returned.is(registry)
        registry.getDataLoader('ownLoader') != null
        registry.keys.contains('ownLoader')
    }

    void "a loader bean's name cannot be unregistered, and the bean loader stays"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()
        DataLoader<String, String> beanLoader = registry.getDataLoader('bookLoader')

        when:
        registry.unregister('bookLoader')

        then:
        IllegalArgumentException rejected = thrown()
        rejected.message.contains("'bookLoader'")
        registry.getDataLoader('bookLoader').is(beanLoader)
    }

    void "unregister removes a loader that application code registered"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()
        registry.register('ownLoader', newLoader())

        when:
        registry.unregister('ownLoader')

        then:
        !registry.keys.contains('ownLoader')
    }

    void "a @Named loader bean's simple class name is not a name it serves, so application code may register it"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()

        when: 'the bean is named by its qualifier, so its class name is free'
        registry.register('contextualLoader', newLoader())

        then:
        registry.keys.contains('contextualLoader')

        when: 'the qualifier name is still served by the bean'
        registry.register('contextual', newLoader())

        then:
        IllegalArgumentException rejected = thrown()
        rejected.message.contains("'contextual'")
    }

    void "computeIfAbsent with a name a loader bean serves returns the bean loader and does not call the mapping function"() {
        given:
        startContext(SCHEMA, SPEC)
        run('{ authors(count: 1) { book } }')
        DataLoaderRegistry registry = REGISTRIES.last()
        def calls = new AtomicInteger()

        when:
        DataLoader<String, String> found = registry.computeIfAbsent('bookLoader') { calls.incrementAndGet(); newLoader() }
        DataLoader<String, String> unused = registry.computeIfAbsent('unusedLoader') { calls.incrementAndGet(); newLoader() }

        then:
        calls.get() == 0
        found.is(registry.getDataLoader('bookLoader'))
        unused.is(registry.getDataLoader('unusedLoader'))
    }

    private static DataLoader<String, String> newLoader() {
        DataLoaderFactory.newDataLoader({ keys -> CompletableFuture.completedFuture(keys) } as BatchLoader<String, String>)
    }

    private static boolean rejects(Closure<?> action) {
        try {
            action.call()
            false
        } catch (IllegalArgumentException e) {
            e.message.contains("'bookLoader'")
        }
    }

    void "a customizer that registers a loader in the registry of its input keeps the library loaders: both batch, each in its own call"() {
        given:
        startContext(SCHEMA, SPEC + '.merged')

        when:
        def result = run('{ authors(count: 5) { id book edition } }')

        then:
        result.errors.isEmpty()
        result.data.authors.every { it.book == 'book-' + it.id && it.edition == 'edition-' + it.id }
        BOOK_BATCHES.get() == 1
        BOOK_KEYS[0].size() == 5
        EDITION_BATCHES.get() == 1
    }

    void "the registry of a customizer replaces the library's: a DataLoader parameter is a field error that names the customizer"() {
        given:
        startContext(SCHEMA, SPEC + '.replaced')

        when:
        def result = run('{ authors(count: 1) { id book } }')

        then:
        result.errors.size() == 1
        result.errors[0].message.contains('ReplacingCustomizer')
        result.errors[0].extensions.code == 'DATA_LOADER_UNAVAILABLE'
        result.errors[0].path == ['authors', 0, 'book']
    }

    void "without batch loader beans no registry is set, so graphql-java keeps its empty one and its no-op dispatch"() {
        given:
        startContext(SCHEMA2, SPEC + '.plain')
        def expected = ExecutionInput.newExecutionInput().query('{ hello(prefix: "x") }').build().dataLoaderRegistry

        when:
        def result = run('{ hello(prefix: "x") }')

        then:
        result.data.hello == 'x'
        REGISTRIES.size() == 1
        REGISTRIES[0].is(expected)
        !(REGISTRIES[0] instanceof LazyDataLoaderRegistry)
        REGISTRIES[0].getDataLoader('anything') == null

        and: 'on graphql-java 22 and later the execution selected NO_OP (21 has no such strategy)'
        !STRATEGIES.isEmpty()
        STRATEGIES.every { it == 'none' || it.is(noOp()) }
    }

    void "a contributor registers a loader in an application without loader beans: it is created on first use and its batch function runs"() {
        given:
        startContext(SCHEMA2, SPEC + '.contributed')

        when:
        def first = run('{ hello(prefix: "a") }')
        def second = run('{ hello(prefix: "b") }')

        then:
        first.errors.isEmpty()
        first.data.hello == 'contributed:a'
        second.data.hello == 'contributed:b'
        CONTRIBUTED_BATCHES.get() == 2
        registries().size() == 2

        when: 'a misspelled name is not found in the registry of an application with a contributor and no loader beans either'
        REGISTRIES.last().getDataLoader('contributd')

        then:
        IllegalArgumentException e = thrown()
        e.message.startsWith("No DataLoader is named 'contributd'. The loaders that exist are: contributed.")
    }

    void "a DataLoaderRegistry bean fails the startup with data-loader-registry-bean and the fix"() {
        when:
        startContext(SCHEMA2, SPEC + '.registry', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.DATA_LOADER_REGISTRY_BEAN
        cause.message.startsWith('[data-loader-registry-bean] ')
        cause.message.contains('RegistryFactory')
        cause.message.contains('shared across operations on one WebSocket connection')
        cause.message.contains('BatchLoader')
        cause.message.contains('GraphQLContextContributor')
        cause.message.contains('@Replaces(DefaultGraphQLInvocation.class)')
    }

    void "a DataLoaderRegistry bean beside an application invocation does not fail a collection of invocations"() {
        when:
        startContext(SCHEMA2, SPEC + '.registry', ['registry.app.invocation': 'true', 'micronaut.graphql.tools.eager-init': eager])
        def all = applicationContext.getBeansOfType(GraphQLInvocation)
        def list = applicationContext.getBean(GraphQLInvocation)

        then:
        all.size() == 2
        all.any { it instanceof LibraryGraphQLInvocation }
        list instanceof RegistryAppInvocation

        where:
        eager << [true, false]
    }

    void "the library's invocation still fails with data-loader-registry-bean when it is selected and not eager"() {
        when:
        startContext(SCHEMA2, SPEC + '.registry', ['micronaut.graphql.tools.eager-init': false])
        applicationContext.getBean(GraphQLInvocation)

        then:
        def e = thrown(Exception)
        causeOfType(e, SchemaBindingException).getCode() == BindingCode.DATA_LOADER_REGISTRY_BEAN
    }

    void "two loaders with one name fail the startup with duplicate-data-loader"() {
        when:
        startContext(SCHEMA2, SPEC + '.duplicate', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.DUPLICATE_DATA_LOADER
        cause.message.contains("'shared'")
        cause.message.contains('@Named')
    }

    void "a DataLoader parameter that matches no loader fails the startup with data-loader-not-found, naming the method"() {
        when:
        startContext(SCHEMA2, SPEC + '.unmatched', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.DATA_LOADER_NOT_FOUND
        cause.message.contains("parameter 'loader' of")
        cause.message.contains('Unmatched#hello')
        cause.message.contains('DataLoader<java.lang.Integer, java.lang.Integer>')
    }

    void "a DataLoader parameter with a wildcard element type, as Kotlin writes it for a non-final class, matches the loader declared without it"() {
        given:
        startContext(SCHEMA2, SPEC + '.wildcard', ['micronaut.graphql.tools.eager-init': true])

        expect:
        run('{ hello(prefix: "a") }').data.hello == 'wild:a'
    }

    void "a DataLoader parameter of other element types than the loader fails with data-loader-not-found and names the parameter types"() {
        when:
        startContext(SCHEMA2, SPEC + '.wildcardMismatch', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.DATA_LOADER_NOT_FOUND
        cause.message.contains('WildcardMismatch#hello')
        cause.message.contains('DataLoader<java.lang.Long, java.util.List<')
    }

    void "a DataLoader parameter that matches two loaders fails the startup unless it is named"() {
        when:
        startContext(SCHEMA2, SPEC + '.ambiguous', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.DATA_LOADER_NOT_FOUND
        cause.message.contains('2 batch loader beans')
        cause.message.contains('@Named')

        when: 'the parameter names the loader'
        applicationContext?.close()
        startContext(SCHEMA2, SPEC + '.named', ['micronaut.graphql.tools.eager-init': true])

        then:
        run('{ hello(prefix: "a") }').data.hello == 'second:a'
    }

    void "a raw DataLoader parameter fails the startup with argument-mismatch"() {
        when:
        startContext(SCHEMA2, SPEC + '.untyped', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.ARGUMENT_MISMATCH
        cause.message.contains('without its key and value types')
    }

    void "a DataLoader parameter fails the startup with execution-context-unavailable when the application replaces the invocation"() {
        when:
        startContext(SCHEMA2, SPEC + '.stepaside', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.EXECUTION_CONTEXT_UNAVAILABLE
        cause.message.contains('a DataLoader')
        cause.message.contains('Query.hello')
    }

    void "a DataLoader parameter fails the startup with execution-context-unavailable when the application invocation is primary"() {
        when:
        startContext(SCHEMA2, SPEC + '.primary', ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def cause = causeOfType(e, SchemaBindingException)
        cause.getCode() == BindingCode.EXECUTION_CONTEXT_UNAVAILABLE
        cause.message.contains('a DataLoader')
        cause.message.contains('PrimaryInvocation')
    }

    @Language('GraphQL')
    static final String SCHEMA2 = """
schema {
  query: Query
}

type Query {
  hello(prefix: String!): String
}
"""

    private static final List<Object> STRATEGIES = Collections.synchronizedList([])

    private static Set<DataLoaderRegistry> registries() {
        Set<DataLoaderRegistry> distinct = Collections.newSetFromMap(new IdentityHashMap<DataLoaderRegistry, Boolean>())
        distinct.addAll(REGISTRIES)
        distinct
    }

    private static Object noOp() {
        try {
            Class.forName('graphql.execution.DataLoaderDispatchStrategy').getField('NO_OP').get(null)
        } catch (ClassNotFoundException ignored) {
            null
        }
    }

    private static Throwable causeOfType(Throwable e, Class<? extends Throwable> type) {
        for (Throwable cause = e; cause != null; cause = cause.cause) {
            if (type.isInstance(cause)) {
                return cause
            }
        }
        throw new AssertionError("No cause of type ${type.simpleName} in ${e}")
    }

    record Marker(String id) implements PropagatedContextElement {
    }

    // ---- the loaders

    /** A batch loader that is no bean. */
    static class NotABean implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys)
        }
    }

    @Requires(property = 'spec.name', pattern = LOADED)
    @Singleton
    static class BookLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            BOOK_BATCHES.incrementAndGet()
            BOOK_KEYS << keys
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'book-' + it] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', pattern = LOADED)
    @Singleton
    @Named('contextual')
    static class ContextualLoader implements BatchLoaderWithContext<Long, String> {
        @Override
        CompletionStage<List<String>> load(List<Long> keys, BatchLoaderEnvironment environment) {
            MARKERS.addAll(PropagatedContext.getOrEmpty().findAll(Marker).toList())
            CompletableFuture.completedFuture(keys.collect { 'context-' + it })
        }
    }

    @Requires(property = 'spec.name', pattern = LOADED)
    @Singleton
    static class NameLoader implements BatchLoader<Integer, Double> {
        @Override
        CompletionStage<List<Double>> load(List<Integer> keys) {
            CompletableFuture.completedFuture(keys.collect { it.doubleValue() })
        }
    }

    @Requires(property = 'spec.name', pattern = LOADED)
    @Singleton
    static class UnusedLoader implements MappedBatchLoaderWithContext<Float, Float> {
        @Override
        CompletionStage<Map<Float, Float>> load(Set<Float> keys, BatchLoaderEnvironment environment) {
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it] } as Map<Float, Float>)
        }
    }

    // ---- the resolvers of the schema with loaders

    @Requires(property = 'spec.name', value = SPEC + '.twin')
    @Factory
    static class TwinFactory {
        @Bean
        @Named('left')
        TwinLoader left() {
            new TwinLoader()
        }

        @Bean
        @Named('right')
        TwinLoader right() {
            new TwinLoader()
        }
    }

    static class TwinLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.both')
    @Singleton
    static class BothLoader implements BatchLoader<String, String>, MappedBatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            CompletableFuture.completedFuture(keys)
        }

        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '\\.(twin|both|none)')
    @Singleton
    @GraphQLRootResolver
    static class ProbeQuery {
        String hello(String prefix, DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            prefix
        }
    }

    @Requires(property = 'spec.name', pattern = LOADED)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        List<Author> authors(int count) {
            (0..<count).collect { new Author(id: it.toString()) }
        }

        List<String> loaders(DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            environment.dataLoaderRegistry.keys.sort()
        }

        CompletionStage<String> contextual(DataLoader<Long, String> loader, DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            loader.load(1L)
        }
    }

    @GraphQLType
    static class Author {
        String id
    }

    @Requires(property = 'spec.name', pattern = LOADED)
    @Singleton
    @GraphQLTypeResolver(Author)
    static class AuthorResolver {
        CompletionStage<String> book(Author author, DataLoader<String, String> loader, DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            loader.load(author.id)
        }

        CompletionStage<String> edition(Author author, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>>getDataLoader('editionLoader').load(author.id)
        }

        CompletionStage<String> bookByName(Author author, DataFetchingEnvironment environment) {
            DataLoader<String, String> loader = environment.getDataLoader('bookLoader')
            loader.load(author.id)
        }

        CompletionStage<String> titled(Author author, DataLoader<String, String> loader, String prefix) {
            loader.load(author.id).thenApply { prefix + it }
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.merged')
    @Singleton
    static class MergingCustomizer implements GraphQLExecutionInputCustomizer {
        @Override
        Publisher<ExecutionInput> customize(ExecutionInput executionInput, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            executionInput.dataLoaderRegistry.register('editionLoader', DataLoaderFactory.newDataLoader({ List<String> keys ->
                EDITION_BATCHES.incrementAndGet()
                CompletableFuture.completedFuture(keys.collect { 'edition-' + it })
            } as BatchLoader<String, String>))
            Mono.just(executionInput)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.replaced')
    @Singleton
    static class ReplacingCustomizer implements GraphQLExecutionInputCustomizer {
        @Override
        Publisher<ExecutionInput> customize(ExecutionInput executionInput, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            Mono.just(executionInput.transform { it.dataLoaderRegistry(new DataLoaderRegistry()) })
        }
    }

    // ---- no loaders

    @Requires(property = 'spec.name', pattern = SPEC + '\\.(plain|registry|duplicate)')
    @Singleton
    @GraphQLRootResolver
    static class PlainQuery {
        String hello(String prefix, DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            prefix
        }
    }

    /** Records the dispatch strategy that graphql-java selected, where the version has the notion. */
    @Requires(property = 'spec.name', value = SPEC + '.plain')
    @Singleton
    static class StrategyRecorder implements GraphQLBuilderCustomizer {
        @Override
        void customize(GraphQL.Builder builder) {
            builder.instrumentation(new SimplePerformantInstrumentation() {
                @Override
                DataFetcher<?> instrumentDataFetcher(DataFetcher<?> dataFetcher, InstrumentationFieldFetchParameters parameters, InstrumentationState state) {
                    def context = parameters.executionContext
                    STRATEGIES << (context.metaClass.respondsTo(context, 'getDataLoaderDispatcherStrategy') ?
                            context.getDataLoaderDispatcherStrategy() : 'none')
                    dataFetcher
                }
            })
        }
    }

    // ---- startup failures

    @Requires(property = 'spec.name', value = SPEC + '.registry')
    @Factory
    static class RegistryFactory {
        @Bean
        @Singleton
        DataLoaderRegistry registry() {
            new DataLoaderRegistry()
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.registry')
    @Requires(property = 'registry.app.invocation', value = 'true')
    @Singleton
    @Primary
    static class RegistryAppInvocation implements GraphQLInvocation {
        @Override
        Publisher<ExecutionResult> invoke(GraphQLInvocationData data, HttpRequest request, MutableHttpResponse<String> response) {
            Mono.empty()
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.duplicate')
    @Singleton
    @Named('shared')
    static class FirstShared implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            CompletableFuture.completedFuture([:] as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.duplicate')
    @Singleton
    @Named('shared')
    static class SecondShared implements BatchLoader<Long, String> {
        @Override
        CompletionStage<List<String>> load(List<Long> keys) {
            CompletableFuture.completedFuture([])
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '\\.(unmatched|ambiguous|named|untyped|stepaside|primary)')
    @Singleton
    @Named('first')
    static class First implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'first:' + it] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '\\.(ambiguous|named)')
    @Singleton
    @Named('second')
    static class Second implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            CompletableFuture.completedFuture(keys.collectEntries { [(it): 'second:' + it] } as Map<String, String>)
        }
    }

    static class WildItem {
        String name
    }

    @Requires(property = 'spec.name', value = SPEC + '.wildcard')
    @Singleton
    static class WildLoader implements MappedBatchLoader<Long, List<WildItem>> {
        @Override
        CompletionStage<Map<Long, List<WildItem>>> load(Set<Long> keys) {
            CompletableFuture.completedFuture(keys.collectEntries { [(it): [new WildItem(name: 'wild')]] } as Map<Long, List<WildItem>>)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.wildcard')
    @Singleton
    @GraphQLRootResolver
    static class Wildcard {
        CompletionStage<String> hello(String prefix, DataLoader<Long, List<? extends WildItem>> loader) {
            loader.load(1L).thenApply { items -> 'wild:' + prefix }
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.wildcardMismatch')
    @Singleton
    static class WildMismatchLoader implements MappedBatchLoader<Long, List<WildItem>> {
        @Override
        CompletionStage<Map<Long, List<WildItem>>> load(Set<Long> keys) {
            CompletableFuture.completedFuture([:])
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.wildcardMismatch')
    @Singleton
    @GraphQLRootResolver
    static class WildcardMismatch {
        CompletionStage<String> hello(String prefix, DataLoader<Long, List<? extends String>> loader) {
            CompletableFuture.completedFuture(prefix)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.contributed')
    @Singleton
    static class RegisteringContributor implements GraphQLContextContributor {
        @Override
        void contribute(GraphQLContext context, GraphQLExecutionRequest request) {
            request.executionInput.dataLoaderRegistry.register('contributed', DataLoaderFactory.newDataLoader({ List<String> keys ->
                CONTRIBUTED_BATCHES.incrementAndGet()
                CompletableFuture.completedFuture(keys.collect { 'contributed:' + it })
            } as BatchLoader<String, String>))
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.contributed')
    @Singleton
    @GraphQLRootResolver
    static class Contributed {
        CompletionStage<String> hello(String prefix, DataFetchingEnvironment environment) {
            REGISTRIES << environment.dataLoaderRegistry
            environment.getDataLoader('contributed').load(prefix)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.unmatched')
    @Singleton
    @GraphQLRootResolver
    static class Unmatched {
        CompletionStage<String> hello(String prefix, DataLoader<Integer, Integer> loader) {
            CompletableFuture.completedFuture(prefix)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.ambiguous')
    @Singleton
    @GraphQLRootResolver
    static class Ambiguous {
        CompletionStage<String> hello(String prefix, DataLoader<String, String> loader) {
            loader.load(prefix)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.named')
    @Singleton
    @GraphQLRootResolver
    static class NamedQuery {
        CompletionStage<String> hello(String prefix, @Named('second') DataLoader<String, String> loader) {
            loader.load(prefix)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.untyped')
    @Singleton
    @GraphQLRootResolver
    static class Untyped {
        CompletionStage<String> hello(String prefix, DataLoader loader) {
            CompletableFuture.completedFuture(prefix)
        }
    }

    @Requires(property = 'spec.name', pattern = SPEC + '\\.(stepaside|primary)')
    @Singleton
    @GraphQLRootResolver
    static class SteppedAside {
        CompletionStage<String> hello(String prefix, DataLoader<String, String> loader) {
            loader.load(prefix)
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.stepaside')
    @Singleton
    @Replaces(DefaultGraphQLInvocation)
    static class OwnInvocation implements GraphQLInvocation {
        @Override
        Publisher<ExecutionResult> invoke(GraphQLInvocationData invocationData, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            Mono.empty()
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.primary')
    @Singleton
    @Primary
    static class PrimaryInvocation implements GraphQLInvocation {
        @Override
        Publisher<ExecutionResult> invoke(GraphQLInvocationData invocationData, HttpRequest httpRequest, MutableHttpResponse<String> httpResponse) {
            Mono.empty()
        }
    }

}
