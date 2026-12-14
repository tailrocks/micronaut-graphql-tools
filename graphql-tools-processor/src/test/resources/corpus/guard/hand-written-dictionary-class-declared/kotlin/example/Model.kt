package example

import io.micronaut.core.annotation.Introspected
import jakarta.annotation.security.RolesAllowed

@Introspected
interface Titled {

    @get:RolesAllowed("ADMIN")
    val title: String?

}

// the class that the dictionary maps the object type Book to: it declares the guard
@Introspected
class SafeBook(@get:RolesAllowed("ADMIN") override val title: String?) : Titled

// an unrelated class that is named like the object type: the dictionary entry wins, so the startup never binds it
@Introspected
class Book(@get:RolesAllowed("ADMIN") override val title: String?) : Titled
