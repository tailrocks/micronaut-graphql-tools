package com.example.model

import io.micronaut.core.`annotation`.Introspected
import io.micronaut.graphql.tools.`annotation`.GraphQLField
import javax.`annotation`.processing.Generated

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public enum class Mood {
    ACTIVE,
    in_progress,
    camelCase,
    @GraphQLField("class")
    CLASS_VALUE,
}
