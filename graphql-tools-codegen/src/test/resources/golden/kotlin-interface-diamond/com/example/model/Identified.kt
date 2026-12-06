package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.String

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public sealed interface Identified {
    public val id: String

    public val label: String
}
