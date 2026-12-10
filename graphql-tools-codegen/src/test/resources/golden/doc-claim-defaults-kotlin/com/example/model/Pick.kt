package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.Int
import kotlin.String

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class Pick(
    public val key: String,
    public val count: Int? = null,
)
