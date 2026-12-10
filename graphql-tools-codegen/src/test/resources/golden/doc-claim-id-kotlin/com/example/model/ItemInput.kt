package com.example.model

import io.micronaut.core.`annotation`.Introspected
import java.util.UUID
import javax.`annotation`.processing.Generated
import kotlin.collections.List

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class ItemInput(
    public val key: UUID,
    public val others: List<UUID>? = null,
)
