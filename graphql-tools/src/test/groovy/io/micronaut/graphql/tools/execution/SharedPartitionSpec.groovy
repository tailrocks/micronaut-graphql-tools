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

import graphql.ExecutionResult
import graphql.schema.DataFetchingEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Named
import jakarta.inject.Singleton
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.MappedBatchLoader
import org.intellij.lang.annotations.Language

import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicInteger

/** The partitioned scope of a shared batch loader cache: one cache for each partition that the application's partitioner names. */
class SharedPartitionSpec extends AbstractSpec {

    static final String SPEC = 'SharedPartitionSpec'
    static final String ANY = SPEC + '(\\..*)?'
    static final String WITH_PARTITIONER = SPEC + '(\\.(one|plain))?'

    static final AtomicInteger MAPPED_BATCHES = new AtomicInteger()
    static final AtomicInteger LIST_BATCHES = new AtomicInteger()
    static final AtomicInteger GLOBAL_BATCHES = new AtomicInteger()
    static final AtomicInteger PARTITIONER_CALLS = new AtomicInteger()
    static final List<Set<String>> MAPPED_KEYS = Collections.synchronizedList([])

    @Language('GraphQL')
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  mapped(p: String, keys: [String!]!): [String]
  list(p: String, keys: [String!]!): [String]
  global(p: String, keys: [String!]!): [String]
  named(p: String, keys: [String!]!): [String]
  caseless(p: String, keys: [String!]!): [String]
}
"""

    static final Map CONFIG = [
            'micronaut.graphql.tools.execution.shared-data-loaders.mapped-loader.scope'   : 'partitioned',
            'micronaut.graphql.tools.execution.shared-data-loaders.mapped-loader.max-size': 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.list-loader.scope'     : 'partitioned',
            'micronaut.graphql.tools.execution.shared-data-loaders.list-loader.max-size'  : 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.global-loader.scope'   : 'global',
            'micronaut.graphql.tools.execution.shared-data-loaders.global-loader.max-size': 10,
            'micronaut.graphql.tools.execution.shared-data-loaders.caseless-loader.scope'   : 'partitioned',
            'micronaut.graphql.tools.execution.shared-data-loaders.caseless-loader.max-size': 10,
    ]

    void setup() {
        MAPPED_BATCHES.set(0)
        LIST_BATCHES.set(0)
        GLOBAL_BATCHES.set(0)
        PARTITIONER_CALLS.set(0)
        MAPPED_KEYS.clear()
    }

    private ExecutionResult get(String field, String partition, String... keys) {
        def list = keys.collect { '"' + it + '"' }.join(', ')
        invoke("query(\$p: String) { ${field}(p: \$p, keys: [${list}]) }".toString(), [p: partition])
    }

    void "two partitions never see the value that the other loaded, and one partition shares it between executions"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def first = get('mapped', 'one', 'a')
        def second = get('mapped', 'two', 'a')

        then:
        first.errors.isEmpty()
        second.errors.isEmpty()
        first.data.mapped == ['a#1']
        second.data.mapped == ['a#2']
        MAPPED_BATCHES.get() == 2

        when:
        def again = get('mapped', 'one', 'a')
        def andOther = get('mapped', 'two', 'a')

        then:
        again.data.mapped == ['a#1']
        andOther.data.mapped == ['a#2']
        MAPPED_BATCHES.get() == 2
        MAPPED_KEYS == [['a'] as Set, ['a'] as Set]
    }

    void "a batch loader of the list kind is split by partition too"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def one = get('list', 'one', 'a', 'b', 'a')
        def two = get('list', 'two', 'a')
        def oneAgain = get('list', 'one', 'b', 'a')

        then:
        one.data.list == ['a#1', 'b#1', 'a#1']
        two.data.list == ['a#2']
        oneAgain.data.list == ['b#1', 'a#1']
        LIST_BATCHES.get() == 2
    }

    void "a loader with the global scope ignores the partition"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def one = get('global', 'one', 'a')
        def two = get('global', 'two', 'a')

        then:
        one.data.global == ['a#1']
        two.data.global == ['a#1']
        GLOBAL_BATCHES.get() == 1
        PARTITIONER_CALLS.get() == 0
    }

    void "the partitioner runs once for an execution, however many partitioned loaders it creates"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('query($p: String) { a: mapped(p: $p, keys: ["a"]) b: list(p: $p, keys: ["b"]) c: mapped(p: $p, keys: ["c"]) }', [p: 'one'])

        then:
        result.errors.isEmpty()
        result.data.a == ['a#1']
        result.data.b == ['b#1']
        PARTITIONER_CALLS.get() == 1
    }

    void "a partitioner that returns null fails the loader and nothing reaches a shared cache"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def missing = get('mapped', null, 'a')

        then:
        !missing.errors.isEmpty()
        missing.errors[0].message.contains('[shared-data-loader-partitioner]')
        missing.errors[0].extensions.code == 'SHARED_CACHE_PARTITION_UNAVAILABLE'
        missing.errors[0].message.contains('Query.mapped')
        !leaks(missing.errors[0].message)
        MAPPED_BATCHES.get() == 0

        when: 'the same key under a partition loads, and is not served to a caller without one'
        def named = get('mapped', 'one', 'a')
        def unnamed = get('mapped', null, 'a')

        then:
        named.errors.isEmpty()
        !unnamed.errors.isEmpty()
        MAPPED_BATCHES.get() == 1
    }

    void "a partitioner that throws fails the loader with the code and the cause"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = get('mapped', 'boom', 'a')

        then:
        !result.errors.isEmpty()
        result.errors[0].message.contains('[shared-data-loader-partitioner]')
        result.errors[0].extensions.code == 'SHARED_CACHE_PARTITION_UNAVAILABLE'
        result.errors[0].message.contains('Query.mapped')
        !leaks(result.errors[0].message)
        MAPPED_BATCHES.get() == 0
    }

    void "a partitioner that throws is asked once for the execution, and every partitioned loader of it fails the same way"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('query($p: String) { a: mapped(p: $p, keys: ["a"]) b: list(p: $p, keys: ["b"]) c: mapped(p: $p, keys: ["c"]) }', [p: 'boom'])

        then:
        result.errors.size() == 3
        result.errors.every { it.extensions.code == 'SHARED_CACHE_PARTITION_UNAVAILABLE' && !leaks(it.message) }
        result.errors*.path*.get(0).toSet() == ['a', 'b', 'c'] as Set
        PARTITIONER_CALLS.get() == 1
        MAPPED_BATCHES.get() == 0
        LIST_BATCHES.get() == 0
    }

    void "a partitioner that returns null is asked once for the execution, and every partitioned loader of it fails"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('query($p: String) { a: mapped(p: $p, keys: ["a"]) b: list(p: $p, keys: ["b"]) c: mapped(p: $p, keys: ["c"]) }', [p: null])

        then:
        result.errors.size() == 3
        result.errors.every { it.extensions.code == 'SHARED_CACHE_PARTITION_UNAVAILABLE' }
        PARTITIONER_CALLS.get() == 1
        MAPPED_BATCHES.get() == 0
        LIST_BATCHES.get() == 0
    }

    void "a partitioner that fails and then would answer is not asked again, so one execution has one answer"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = invoke('query($p: String) { a: mapped(p: $p, keys: ["a"]) b: list(p: $p, keys: ["b"]) }', [p: 'flaky'])

        then:
        result.errors.size() == 2
        result.data.a == null
        result.data.b == null
        PARTITIONER_CALLS.get() == 1
        LIST_BATCHES.get() == 0
    }

    void "a loader that is looked up by name fails with the code too, and the client sees no partitioner internals"() {
        given:
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = get('named', 'boom', 'a')

        then:
        result.errors.size() == 1
        result.errors[0].extensions.code == 'SHARED_CACHE_PARTITION_UNAVAILABLE'
        result.errors[0].message.contains('[shared-data-loader-partitioner]')
        result.errors[0].path == ['named']
        !leaks(result.errors[0].message)
        !leaks(result.errors[0].toString())
        MAPPED_BATCHES.get() == 0

        when: 'a partition that is named loads through the same lookup'
        def named = get('named', 'one', 'a')

        then:
        named.errors.isEmpty()
        named.data.named == ['a#1']
    }

    /** True when a client-visible text names the partitioner or the cause of its failure. */
    private static boolean leaks(String text) {
        text.contains('VariablePartitioner') || text.contains('no tenant') || text.contains('IllegalStateException') ||
                text.contains('threw') || text.contains('returned null')
    }

    void "a partitioned loader without a partitioner bean fails the startup with the code and the fix"() {
        when:
        startContext(SCHEMA, SPEC + '.none', CONFIG + ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-partitioner] ')
        message.contains('shared-data-loaders.')
        message.contains('has none')
        message.contains('GraphQLSharedCachePartitioner')
    }

    void "two partitioner beans fail the startup and the message names both"() {
        when:
        startContext(SCHEMA, SPEC + '.two', CONFIG + ['micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-partitioner] ')
        message.contains('the application has 2')
        message.contains('VariablePartitioner')
        message.contains('OtherPartitioner')
    }

    void "a partitioner bean without a partitioned loader changes nothing"() {
        given:
        startContext(SCHEMA, SPEC + '.plain', CONFIG.findAll { it.key.contains('global-loader') } + ['micronaut.graphql.tools.eager-init': true])

        when:
        def result = get('global', 'one', 'a')

        then:
        result.errors.isEmpty()
        PARTITIONER_CALLS.get() == 0
    }

    void "a scope that is neither global nor partitioned fails the startup, and the message names both"() {
        when:
        startContext(SCHEMA, SPEC, CONFIG + ['micronaut.graphql.tools.execution.shared-data-loaders.mapped-loader.scope': 'tenant',
                                             'micronaut.graphql.tools.eager-init': true])

        then:
        def e = thrown(Exception)
        def message = startupMessage(e)
        message.startsWith('[shared-data-loader-config] ')
        message.contains("'tenant'")
        message.contains("'global' or 'partitioned'")
    }

    /** The message of the failure that the startup raised: the cause that carries a code, not the wrapper that lists the failures. */
    private static String startupMessage(Throwable e) {
        for (Throwable cause = e; cause != null; cause = cause.cause) {
            if (cause.message != null && cause.message.startsWith('[shared-data-loader-')) {
                return cause.message
            }
        }
        throw new AssertionError("No shared-data-loader failure in ${e}")
    }

    void "a partitioned mapped loader answers by the lookup rules of the map that its batch function returns"() {
        given: 'a batch function that answers with a case-insensitive map of rows with keys in lower case'
        startContext(SCHEMA, SPEC, CONFIG)

        when:
        def result = get('caseless', 'one', 'ABC')

        then:
        result.errors.isEmpty()
        result.data.caseless == ['row abc']
    }

    // ---- the beans

    @Requires(property = 'spec.name', pattern = WITH_PARTITIONER + '|' + SPEC + '\\.two')
    @Singleton
    static class VariablePartitioner implements GraphQLSharedCachePartitioner {
        @Override
        Object partition(GraphQLExecutionRequest request) {
            PARTITIONER_CALLS.incrementAndGet()
            def partition = request.executionInput.variables.get('p')
            if (partition == 'boom') {
                throw new IllegalStateException('no tenant')
            }
            if (partition == 'flaky') {
                // fails for the first caller of an execution, and would answer for a second one
                if (PARTITIONER_CALLS.get() == 1) {
                    throw new IllegalStateException('no tenant')
                }
                return 'late'
            }
            partition
        }
    }

    @Requires(property = 'spec.name', value = SPEC + '.two')
    @Singleton
    static class OtherPartitioner implements GraphQLSharedCachePartitioner {
        @Override
        Object partition(GraphQLExecutionRequest request) {
            'other'
        }
    }

    @Requires(property = 'spec.name', pattern = ANY)
    @Singleton
    @Named('mappedLoader')
    static class MappedLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int batch = MAPPED_BATCHES.incrementAndGet()
            MAPPED_KEYS << keys
            // the loader does not know the partition; the number of the batch call says which load a value came from
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + batch] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', pattern = ANY)
    @Singleton
    @Named('listLoader')
    static class ListLoader implements BatchLoader<String, String> {
        @Override
        CompletionStage<List<String>> load(List<String> keys) {
            int batch = LIST_BATCHES.incrementAndGet()
            CompletableFuture.completedFuture(keys.collect { it + '#' + batch })
        }
    }

    @Requires(property = 'spec.name', pattern = ANY)
    @Singleton
    @Named('globalLoader')
    static class GlobalLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            int batch = GLOBAL_BATCHES.incrementAndGet()
            CompletableFuture.completedFuture(keys.collectEntries { [(it): it + '#' + batch] } as Map<String, String>)
        }
    }

    @Requires(property = 'spec.name', pattern = ANY)
    @Singleton
    @Named('caselessLoader')
    static class CaselessLoader implements MappedBatchLoader<String, String> {
        @Override
        CompletionStage<Map<String, String>> load(Set<String> keys) {
            Map<String, String> rows = new TreeMap<>(String.CASE_INSENSITIVE_ORDER)
            keys.each { rows.put(it.toLowerCase(), 'row ' + it.toLowerCase()) }
            CompletableFuture.completedFuture(rows)
        }
    }

    @Requires(property = 'spec.name', pattern = ANY)
    @Singleton
    @GraphQLRootResolver
    static class Query {
        CompletionStage<List<String>> mapped(String p, List<String> keys, @Named('mappedLoader') DataLoader<String, String> loader) {
            loader.loadMany(keys)
        }

        CompletionStage<List<String>> list(String p, List<String> keys, @Named('listLoader') DataLoader<String, String> loader) {
            loader.loadMany(keys)
        }

        CompletionStage<List<String>> named(String p, List<String> keys, DataFetchingEnvironment environment) {
            environment.<DataLoader<String, String>> getDataLoader('mappedLoader').loadMany(keys)
        }

        CompletionStage<List<String>> caseless(String p, List<String> keys, @Named('caselessLoader') DataLoader<String, String> loader) {
            loader.loadMany(keys)
        }

        CompletionStage<List<String>> global(String p, List<String> keys, @Named('globalLoader') DataLoader<String, String> loader) {
            loader.loadMany(keys)
        }
    }

}
