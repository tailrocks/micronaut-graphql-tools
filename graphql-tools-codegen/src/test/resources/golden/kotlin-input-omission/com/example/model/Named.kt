package com.example.model

import io.micronaut.core.`annotation`.Introspected
import javax.`annotation`.processing.Generated
import kotlin.Deprecated
import kotlin.Int
import kotlin.String
import kotlin.collections.List

/**
 * A node with a name.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public sealed interface Named : Node {
    /**
     * The display name.
     */
    public val name: String

    public val nickname: String?

    public val children: List<Node>

    @Deprecated("Use name. Not <b>this</b> & not @that.")
    public val oldName: String?

    public val count: Int?
}
