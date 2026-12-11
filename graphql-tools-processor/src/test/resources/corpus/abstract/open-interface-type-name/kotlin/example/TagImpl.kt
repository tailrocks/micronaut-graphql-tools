package example

import io.micronaut.core.annotation.Introspected

@Introspected
class TagImpl : TagEntity {

    override val id: String = "1"

    override val label: String = "first"

}
