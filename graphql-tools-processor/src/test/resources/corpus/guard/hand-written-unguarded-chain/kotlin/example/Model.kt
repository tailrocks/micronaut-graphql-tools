package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface Ranked {

    val rank: Int?

}

@Introspected
interface Documented : Ranked

@Introspected
class HandPlaced(override val rank: Int?) : Documented
