package com.example.model

import io.micronaut.core.`annotation`.Introspected
import java.util.UUID
import javax.`annotation`.processing.Generated

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class Item(
    public val id: UUID,
    public val parent: UUID?,
)
