package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface Staged {

    val level: Int?

}

@Introspected
interface Phased : Staged

@Introspected
class HandPhased(@get:RolesAllowed("ADMIN") override val level: Int?) : Phased
