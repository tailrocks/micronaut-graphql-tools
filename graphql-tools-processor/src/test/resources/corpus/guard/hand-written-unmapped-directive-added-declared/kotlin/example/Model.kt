package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface Base {

    val x: Int?

}

@Introspected
interface Tagged : Base

@Introspected
class HandTagged(@get:RolesAllowed("ADMIN") override val x: Int?) : Tagged
