package com.example.model

import io.micronaut.core.`annotation`.Introspected
import io.micronaut.core.`annotation`.TypeHint
import javax.`annotation`.processing.Generated
import kotlin.String

@Generated("io.micronaut.graphql.tools.codegen")
@TypeHint(value = [Int::class, Long::class, Boolean::class, Array<String>::class, IntArray::class, Array<Array<java.lang.String>>::class])
@Introspected
public sealed interface Node {
    public val id: String
}
