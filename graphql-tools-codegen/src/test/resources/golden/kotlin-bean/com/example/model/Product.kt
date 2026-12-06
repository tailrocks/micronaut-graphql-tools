package com.example.model

import io.micronaut.core.`annotation`.Introspected
import java.util.Objects
import javax.`annotation`.processing.Generated
import kotlin.Any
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
public class Product : Named, SearchResult {
    override lateinit var id: String

    override lateinit var name: String

    override var nickname: String? = null

    override lateinit var children: List<Node>

    override var oldName: String? = null

    override var count: Int = 0

    public var price: Double = 0.0

    public var inStock: Boolean = false

    public var color: Color? = null

    public var tags: List<String>? = null

    public var matrix: List<List<Int?>>? = null

    override fun equals(other: Any?): Boolean {
        if (this === other) {
            return true
        }
        if (other !is Product) {
            return false
        }
        return Objects.equals(this.id, other.id) && Objects.equals(this.name, other.name) && Objects.equals(this.nickname, other.nickname) && Objects.equals(this.children, other.children) && Objects.equals(this.oldName, other.oldName) && Objects.equals(this.count, other.count) && Objects.equals(this.price, other.price) && Objects.equals(this.inStock, other.inStock) && Objects.equals(this.color, other.color) && Objects.equals(this.tags, other.tags) && Objects.equals(this.matrix, other.matrix)
    }

    override fun hashCode(): Int {
        return Objects.hash(id, name, nickname, children, oldName, count, price, inStock, color, tags, matrix)
    }

    override fun toString(): String {
        return "Product{" + "id=" + id + ", name=" + name + ", nickname=" + nickname + ", children=" + children + ", oldName=" + oldName + ", count=" + count + ", price=" + price + ", inStock=" + inStock + ", color=" + color + ", tags=" + tags + ", matrix=" + matrix + "}"
    }
}
