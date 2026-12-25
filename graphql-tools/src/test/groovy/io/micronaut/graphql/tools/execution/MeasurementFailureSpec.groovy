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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import graphql.ExecutionResult
import graphql.analysis.FieldComplexityCalculator
import graphql.analysis.FieldComplexityEnvironment
import io.micronaut.context.annotation.Requires
import io.micronaut.core.annotation.Nullable
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.annotation.GraphQLInput
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import io.micronaut.graphql.tools.annotation.GraphQLType
import io.micronaut.graphql.tools.annotation.GraphQLTypeResolver
import io.micronaut.graphql.tools.execution.GraphQLProtectionListener
import io.micronaut.graphql.tools.execution.GraphQLProtectionMeasurement
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory

import java.util.concurrent.atomic.AtomicInteger

/**
 * An operation that graphql-java cannot measure for the depth or complexity limit: it coerces the arguments of every field while
 * it measures, and a null that only the execution of that field would reject stops the measurement. An observe-only limit answers
 * as without limits, and an enforced limit answers with its own kind of error.
 */
class MeasurementFailureSpec extends AbstractSpec {

    static final String SPEC_NAME = 'MeasurementFailureSpec'

    static final String PROTECTION = 'micronaut.graphql.tools.protection.'

    static final AtomicInteger RESOLVED = new AtomicInteger()

    @Language('GraphQL')
    static final String SCHEMA = """
type Query {
  ping: String
  top(n: Int! = 3): String
  item: Item
  find(by: Filter): String
}

type Item {
  price(n: Int! = 3): String
}

input Filter {
  size: Int! = 3
}
"""

    static final Map SKIPPED_FIELD = [query    : 'query Q($n: Int, $w: Boolean!) { ping top(n: $n) @include(if: $w) }',
                                      variables: [n: null, w: false]]
    static final Map NULL_PARENT = [query: 'query Q($n: Int) { item { price(n: $n) } }', variables: [n: null]]
    static final Map NULL_ARGUMENT = [query: 'query Q($n: Int) { ping top(n: $n) }', variables: [n: null]]
    static final Map NULL_INPUT_FIELD = [query: 'query Q($s: Int) { ping find(by: {size: $s}) }', variables: [s: null]]

    void "an observe-only #limit limit does not change the answer: #name"() {
        given:
        startContext(SCHEMA, SPEC_NAME)
        Map unlimited = invoke(request.query, request.variables).toSpecification()
        applicationContext.close()
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + limit): 1000, (PROTECTION + limit + '-observe-only'): true])

        expect:
        invoke(request.query, request.variables).toSpecification() == unlimited

        where:
        [limit, name] << [['max-depth', 'max-complexity'],
                          ['SKIPPED_FIELD', 'NULL_PARENT', 'NULL_ARGUMENT', 'NULL_INPUT_FIELD']].combinations()
        request = MeasurementFailureSpec."$name"
    }

    void "an enforced #limit limit rejects an operation that it cannot measure, and runs no resolver: #name"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + limit): 1000, (PROTECTION + 'count-fragments'): 'deduplicated'])
        RESOLVED.set(0)

        when:
        ExecutionResult result = invoke(request.query, request.variables)

        then:
        result.data == null
        result.errors.size() == 1
        result.errors[0].errorType.toString() == 'ExecutionAborted'
        result.errors[0].message == "The operation could not be measured against the $limit limit, so it was not executed. " +
                "Check the variables and arguments for a null where the schema requires a value."
        RESOLVED.get() == 0

        where:
        [limit, name] << [['max-depth', 'max-complexity'],
                          ['SKIPPED_FIELD', 'NULL_PARENT', 'NULL_ARGUMENT', 'NULL_INPUT_FIELD']].combinations()
        request = MeasurementFailureSpec."$name"
    }

    void "an enforced #limit limit that cannot measure an operation tells the listeners that it rejected"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + limit): 1000, (PROTECTION + 'count-fragments'): 'deduplicated', 'spec.listener': 'true'])
        Listener.REJECTED.clear()
        Listener.MEASURED.clear()

        when:
        ExecutionResult result = invoke(NULL_ARGUMENT.query, NULL_ARGUMENT.variables)

        then:
        result.errors*.errorType*.toString() == ['ExecutionAborted']
        Listener.REJECTED == [limit]
        Listener.MEASURED*.depth() == [null]
        Listener.MEASURED*.complexity() == [null]

        where:
        limit << ['max-depth', 'max-complexity']
    }

    void "a measurement that fails on every request is logged at WARN once, without the document or a value"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'max-depth'): 1000, (PROTECTION + 'max-depth-observe-only'): true,
                                         (PROTECTION + 'count-fragments'): 'deduplicated'])
        Logger logger = (Logger) LoggerFactory.getLogger('io.micronaut.graphql.tools.internal.protection')
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)

        when:
        3.times { invoke('query Hidden($n: Int) { ping top(n: $n) }', [n: null]) }
        def warnings = appender.list.findAll { it.level == Level.WARN }

        then:
        warnings.size() == 1
        warnings[0].formattedMessage.contains('Hidden')
        warnings[0].formattedMessage.contains('max-depth')
        !warnings[0].formattedMessage.contains('top')
        !warnings[0].formattedMessage.contains('$n')
        warnings[0].throwableProxy == null

        cleanup:
        logger.detachAppender(appender)
    }

    void "the warning of a failed measurement cuts an operation name of more than 256 characters"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + 'max-depth'): 1000, (PROTECTION + 'max-depth-observe-only'): true,
                                         (PROTECTION + 'count-fragments'): 'deduplicated'])
        Logger logger = (Logger) LoggerFactory.getLogger('io.micronaut.graphql.tools.internal.protection')
        def appender = new ListAppender<ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)

        when:
        invoke("query ${'n' * 300}(\$n: Int) { ping top(n: \$n) }", [n: null])
        def warnings = appender.list.findAll { it.level == Level.WARN }

        then:
        warnings.size() == 1
        warnings[0].formattedMessage.contains('n' * 256 + ' could not be measured')
        !warnings[0].formattedMessage.contains('n' * 257)

        cleanup:
        logger.detachAppender(appender)
    }

    void "with expanded fragments and no calculator, an enforced #limit limit measures the operation: #name"() {
        given:
        startContext(SCHEMA, SPEC_NAME)
        Map unlimited = invoke(request.query, request.variables).toSpecification()
        applicationContext.close()
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + limit): 1000])

        expect:
        invoke(request.query, request.variables).toSpecification() == unlimited

        where:
        [limit, name] << [['max-depth', 'max-complexity'],
                          ['SKIPPED_FIELD', 'NULL_PARENT', 'NULL_ARGUMENT', 'NULL_INPUT_FIELD']].combinations()
        request = MeasurementFailureSpec."$name"
    }

    void "with a calculator, an argument that cannot be read stops the complexity limit and not the depth limit: #name"() {
        given:
        startContext(SCHEMA, SPEC_NAME, [(PROTECTION + limit): 1000, 'spec.calculator': 'true'])
        RESOLVED.set(0)

        when:
        ExecutionResult result = invoke(request.query, request.variables)

        then:
        (result.data == null) == rejected
        (RESOLVED.get() == 0) == rejected
        !rejected || result.errors[0].message.startsWith("The operation could not be measured against the $limit limit")

        where:
        limit            | name               || rejected
        'max-depth'      | 'NULL_ARGUMENT'    || false
        'max-complexity' | 'NULL_ARGUMENT'    || true
        'max-complexity' | 'NULL_INPUT_FIELD' || true
        // a field that is skipped is not read
        'max-complexity' | 'SKIPPED_FIELD'    || false
        request = MeasurementFailureSpec."$name"
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'MeasurementFailureSpec')
    @Requires(property = 'spec.calculator', value = 'true')
    static class OnePerField implements FieldComplexityCalculator {
        @Override
        int calculate(FieldComplexityEnvironment environment, int childComplexity) {
            1 + childComplexity
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'MeasurementFailureSpec')
    @GraphQLRootResolver
    static class Query {

        String ping() {
            RESOLVED.incrementAndGet()
            'pong'
        }

        String top(int n) {
            RESOLVED.incrementAndGet()
            "top $n"
        }

        @Nullable
        Item item() {
            RESOLVED.incrementAndGet()
            null
        }

        String find(@Nullable Filter by) {
            RESOLVED.incrementAndGet()
            "found ${by?.size}"
        }
    }

    @GraphQLType
    static class Item {
    }

    @Requires(property = 'spec.listener', value = 'true')
    @Singleton
    static class Listener implements GraphQLProtectionListener {
        static final List<String> REJECTED = Collections.synchronizedList([])
        static final List<GraphQLProtectionMeasurement> MEASURED = Collections.synchronizedList([])

        @Override
        void onMeasured(GraphQLProtectionMeasurement measurement) {
            MEASURED << measurement
            if (measurement.depthExceeded() && !measurement.depthObserveOnly()) {
                REJECTED << 'max-depth'
            }
            if (measurement.complexityExceeded() && !measurement.complexityObserveOnly()) {
                REJECTED << 'max-complexity'
            }
        }
    }

    @Singleton
    @Requires(property = 'spec.name', value = 'MeasurementFailureSpec')
    @GraphQLTypeResolver(Item)
    static class ItemResolver {

        String price(Item item, int n) {
            "price $n"
        }
    }

    @GraphQLInput
    static class Filter {
        Integer size
    }
}
