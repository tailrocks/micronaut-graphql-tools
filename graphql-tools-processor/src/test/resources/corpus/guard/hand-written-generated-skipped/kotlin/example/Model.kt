package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface Base {

    val x: Int?

}

@Introspected
interface Tagged : Base

@javax.annotation.processing.Generated("io.micronaut.graphql.tools.codegen")
@Introspected
class HandTagged(override val x: Int?) : Tagged
