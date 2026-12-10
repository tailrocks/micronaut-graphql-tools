package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.Any

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class Doc(
    public val body: Any?,
    public val mood: Mood,
)
