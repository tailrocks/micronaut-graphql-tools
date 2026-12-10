package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface Q1 {

    @get:RolesAllowed("ADMIN")
    val x: Int?

}

@Introspected
interface Q2 : Q1

@Introspected
class HandQ2(@get:RolesAllowed("ADMIN") override val x: Int?) : Q2
