package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.String

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class BookInput(
    public val Title: String,
    public val aB: String? = null,
)
