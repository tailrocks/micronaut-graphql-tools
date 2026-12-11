package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface Staged {

    @get:RolesAllowed("ADMIN")
    val level: Int?

}

@Introspected
interface OpenStage : Staged {

    @get:RolesAllowed("ADMIN")
    override val level: Int?

}

@Introspected
class HandOpenStage(override val level: Int?) : OpenStage
