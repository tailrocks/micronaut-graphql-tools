package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface PA {

    @get:RolesAllowed("ADMIN")
    val x: Int?

}

@Introspected
interface PD : PA

@Introspected
class HandPD(@get:RolesAllowed("AUDITOR") override val x: Int?) : PD
