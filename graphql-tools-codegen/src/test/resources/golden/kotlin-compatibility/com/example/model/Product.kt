package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.Boolean
import kotlin.Double
import kotlin.Int
import kotlin.String
import kotlin.collections.List

/**
 * A thing for sale.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public data class Product(
    override val id: String,
    override val name: String,
    override val nickname: String?,
    override val children: List<Node>,
    override val oldName: String?,
    override val count: Int,
    public val price: Double,
    public val inStock: Boolean,
    public val color: Color?,
    public val tags: List<String>?,
    public val matrix: List<List<Int?>>?,
) : Named,
    SearchResult
