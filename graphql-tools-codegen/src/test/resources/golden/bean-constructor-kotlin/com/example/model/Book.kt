package com.example.model

import io.micronaut.core.`annotation`.Introspected
import java.util.Objects
import javax.`annotation`.processing.Generated
import kotlin.Any
import kotlin.Boolean
import kotlin.Int
import kotlin.String

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public class Book() {
    public lateinit var id: String

    public lateinit var title: String

    public var rating: Int? = null

    public constructor(
        id: String,
        title: String,
        rating: Int?,
    ) : this() {
        this.id = id
        this.title = title
        this.rating = rating
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) {
            return true
        }
        if (other !is Book) {
            return false
        }
        return Objects.equals(this.id, other.id) && Objects.equals(this.title, other.title) && Objects.equals(this.rating, other.rating)
    }

    override fun hashCode(): Int {
        return Objects.hash(id, title, rating)
    }

    override fun toString(): String {
        return "Book{" + "id=" + id + ", title=" + title + ", rating=" + rating + "}"
    }
}
