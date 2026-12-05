package com.example.model

import io.micronaut.core.`annotation`.Introspected
import io.micronaut.core.`annotation`.TypeHint
import java.lang.SuppressWarnings
import javax.`annotation`.processing.Generated
import kotlin.Deprecated
import kotlin.Int
import kotlin.String

/**
 * @property old Deprecated: Use name.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
@TypeHint(value = [java.lang.String::class, java.lang.Integer::class])
@SuppressWarnings(value = ["item", "unchecked"])
public data class Item(
    @get:SuppressWarnings(value = ["item-id", "unchecked"])
    override val id: String,
    @get:SuppressWarnings(value = ["name", "unchecked"])
    public val name: String?,
    @Deprecated("Use name.")
    public val old: Int?,
) : Node
