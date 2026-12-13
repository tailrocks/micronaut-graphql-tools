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

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.AbstractSpec
import io.micronaut.graphql.tools.manifest.BindingManifest
import io.micronaut.graphql.tools.internal.wiring.GraphQLRuntimeWiringGenerator
import io.micronaut.graphql.tools.config.GraphQLToolsConfiguration
import io.micronaut.graphql.tools.annotation.GraphQLInput
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import org.intellij.lang.annotations.Language
import org.slf4j.LoggerFactory

/**
 * The rows of the strict input checks that assert a WARN log line, which the binding corpus cannot state. The verdicts, the
 * manifest lines and the conversions moved to the corpus cases under input/ and severity/ (#807).
 */
class InputStrictModeSpec extends AbstractSpec {

    static final String SPEC_EXTRA = "InputStrictModeSpecExtra"
    static final String SPEC_PRIMITIVE_PROPERTY = "InputStrictModeSpecPrimitiveProperty"

    static final String UNMAPPED = GraphQLToolsConfiguration.PREFIX + '.checks.unmapped-input-property'

    @Language("GraphQL")
    static final String SCHEMA = """
schema {
  query: Query
}

type Query {
  order(items: [ItemInput!]): String
  basket(basket: BasketInput): String
}

input BasketInput {
  owner: String
  items: [ItemInput!]
}

input ItemInput {
  sku: String!
  quantity: Int
}
"""

    @Language("GraphQL")
    static final String SCHEMA_PRIMITIVE_PROPERTY = """
schema {
  query: Query
}

type Query {
  order(line: LineInput!): String
}

input LineInput {
  sku: String!
  quantity: Int
}
"""

    ListAppender<ILoggingEvent> appender

    void setup() {
        appender = new ListAppender<>()
        appender.start()
        generatorLogger().addAppender(appender)
    }

    void cleanup() {
        generatorLogger().detachAppender(appender)
    }

    private static Logger generatorLogger() {
        return (Logger) LoggerFactory.getLogger(GraphQLRuntimeWiringGenerator)
    }

    void "checks.unmapped-input-property=warn accepts them, logs them and lists them in the manifest"() {
        given:
        startContext(SCHEMA, SPEC_EXTRA, [(UNMAPPED): 'warn'])

        when:
        def result = executeQuery('{ basket(basket: {owner: "jane", items: [{sku: "a", quantity: 2}]}) }')

        then:
        result.errors.isEmpty()
        applicationContext.getBean(BindingManifest).diagnostics.contains(
                "!unmapped-input-property ${ExtraItem.name}#discount".toString())
        appender.list.any {
            it.level == Level.WARN && it.formattedMessage.startsWith("[unmapped-input-property] " +
                    "micronaut.graphql.tools.checks.unmapped-input-property is warn, so the startup goes on:")
        }
    }

    void "checks.unmapped-input-property=ignore accepts them and the manifest has no line for them"() {
        given:
        startContext(SCHEMA, SPEC_EXTRA, [(UNMAPPED): 'ignore'])

        when:
        def result = executeQuery('{ basket(basket: {owner: "jane", items: [{sku: "a", quantity: 2}]}) }')

        then:
        result.errors.isEmpty()
        result.data.basket == 'jane: a x 2 (legacyCode=none, giftWrap=false)'
        applicationContext.getBean(BindingManifest).diagnostics.isEmpty()
        appender.list.findAll { it.level == Level.WARN }.isEmpty()
    }

    void "checks.nullable-primitive=warn accepts a primitive for a nullable built-in scalar and logs it"() {
        given:
        startContext(SCHEMA_PRIMITIVE_PROPERTY, SPEC_PRIMITIVE_PROPERTY,
                [(GraphQLToolsConfiguration.PREFIX + '.checks.nullable-primitive'): 'warn'])

        when:
        def result = executeQuery('{ order(line: {sku: "a", quantity: 3}) }')

        then:
        result.errors.isEmpty()
        applicationContext.getBean(BindingManifest).diagnostics == ['!nullable-primitive LineInput.quantity']
        appender.list.any {
            it.level == Level.WARN && it.formattedMessage.startsWith("[nullable-primitive] " +
                    "micronaut.graphql.tools.checks.nullable-primitive is warn, so the startup goes on:")
        }
    }

    @Requires(property = 'spec.name', value = SPEC_EXTRA)
    @Singleton
    @GraphQLRootResolver
    static class ExtraQuery {
        String basket(ExtraBasket basket) {
            def item = basket.items[0]
            return "${basket.owner}: ${item.sku} x ${item.quantity} (legacyCode=${item.legacyCode}, giftWrap=${basket.giftWrap})"
        }

        String order(List<ExtraItem> items) {
            return null
        }
    }

    @Requires(property = 'spec.name', value = SPEC_PRIMITIVE_PROPERTY)
    @Singleton
    @GraphQLRootResolver
    static class PrimitivePropertyQuery {
        String order(LineInput line) {
            return "${line.sku} x ${line.quantity}"
        }
    }

    @GraphQLInput
    static class ExtraItem {
        String sku
        Integer quantity
        String legacyCode = 'none'
        BigDecimal discount
    }

    @GraphQLInput
    static class ExtraBasket {
        String owner
        List<ExtraItem> items
        boolean giftWrap
    }

    @GraphQLInput
    static class LineInput {
        String sku
        int quantity
    }

}
