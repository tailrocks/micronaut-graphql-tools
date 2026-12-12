package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface PA {

    @get:RolesAllowed("ADMIN")
    val x: Int?

}

abstract class Base : PA

@Introspected
class HandPA(@get:RolesAllowed("ADMIN") override val x: Int?) : Base()
