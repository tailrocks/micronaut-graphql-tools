package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.String
import kotlin.collections.List

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class BookInput(
    public val id: String? = null,
    public val title: String,
    public val tags: List<String>? = null,
    public val note: String? = null,
)
