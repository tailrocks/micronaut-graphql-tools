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
package example.tck

import graphql.language.StringValue
import graphql.schema.Coercing
import graphql.schema.CoercingParseValueException
import graphql.schema.GraphQLScalarType
import groovy.transform.CompileStatic
import io.micronaut.context.annotation.Bean
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.mapping.GraphQLScalarMapping
import io.micronaut.graphql.tools.annotation.GraphQLInput
import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton

// The fixtures of the TCK scenario `input-errors`.

@CompileStatic
@GraphQLInput
class Basket {
    List<BasketLine> lines
}

@CompileStatic
@GraphQLInput
class BasketLine {
    UUID ticket
}

@CompileStatic
@GraphQLInput
class Guarded {
    int size

    void setSize(int size) {
        throw new IllegalStateException('internal detail')
    }
}

@CompileStatic
class Docket {
    final String text

    Docket(String text) {
        this.text = text
    }
}

@CompileStatic
@Factory
@Requires(property = 'tck.scenario', value = 'input-errors')
class InputErrorsScalars {

    @Bean
    @Singleton
    GraphQLScalarMapping docket() {
        return GraphQLScalarMapping.builder(GraphQLScalarType.newScalar().name('Docket').coercing(new Coercing<Object, Object>() {
            @Override
            Object serialize(Object value) {
                throw new CoercingParseValueException('internal docket detail')
            }

            @Override
            Object parseValue(Object value) {
                throw new CoercingParseValueException('the docket is refused')
            }

            @Override
            Object parseLiteral(Object value) {
                throw new CoercingParseValueException('the docket is refused')
            }
        }).build()).outputClasses(Docket).inputClasses(Docket).build()
    }

    @Bean
    @Singleton
    GraphQLScalarMapping ticket() {
        return GraphQLScalarMapping.builder(GraphQLScalarType.newScalar().name('Ticket').coercing(new Coercing<Object, String>() {
            @Override
            String serialize(Object value) {
                return value.toString()
            }

            @Override
            Object parseValue(Object value) {
                return value
            }

            @Override
            Object parseLiteral(Object value) {
                return ((StringValue) value).value
            }
        }).build()).outputClasses(UUID).inputClasses(UUID).build()
    }

    @Bean
    @Singleton
    GraphQLScalarMapping blob() {
        return GraphQLScalarMapping.builder(GraphQLScalarType.newScalar().name('Blob').coercing(new Coercing<Object, Object>() {
            @Override
            Object serialize(Object value) {
                return value
            }

            @Override
            Object parseValue(Object value) {
                return value
            }

            @Override
            Object parseLiteral(Object value) {
                throw new UnsupportedOperationException()
            }
        }).build()).outputClasses(Map).inputClasses(Map).build()
    }
}

@CompileStatic
@Singleton
@GraphQLRootResolver
@Requires(property = 'tck.scenario', value = 'input-errors')
class InputErrorsQueries {

    String fine() {
        return 'fine'
    }

    String ticket(UUID id) {
        return id.toString()
    }

    String ticketNonNull(UUID id) {
        return id.toString()
    }

    String tickets(List<UUID> ids) {
        return ids.toString()
    }

    String blob(Map<String, Object> data) {
        return data.toString()
    }

    String basket(Basket basket) {
        return basket.lines[0].ticket.toString()
    }

    String guarded(Guarded guarded) {
        return 'unreachable'
    }

    Docket docket() {
        return new Docket('internal docket detail')
    }

    String docketed(Docket at) {
        return at.text
    }
}
