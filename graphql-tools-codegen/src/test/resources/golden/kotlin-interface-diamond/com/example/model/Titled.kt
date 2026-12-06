package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.String

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public sealed interface Titled : Identified {
    public val title: String

    /**
     * Documented here, so it stays.
     */
    override val label: String
}
