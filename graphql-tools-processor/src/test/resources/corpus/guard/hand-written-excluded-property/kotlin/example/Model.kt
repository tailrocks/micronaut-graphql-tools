package example

import io.micronaut.core.annotation.Introspected
import io.micronaut.graphql.tools.annotation.GraphQLField
import jakarta.annotation.security.RolesAllowed

@Introspected
interface PA {

    @get:RolesAllowed("ADMIN")
    val x: Int?

}

open class Base(override val x: Int?) : PA

@Introspected(excludes = ["x"])
class HandPA : Base(1) {

    @GraphQLField("x")
    @RolesAllowed("ADMIN")
    fun guardedX(): Int? = x

}
