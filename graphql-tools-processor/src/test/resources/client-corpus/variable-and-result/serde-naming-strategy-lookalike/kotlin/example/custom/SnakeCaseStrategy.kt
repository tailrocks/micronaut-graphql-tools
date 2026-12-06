package example.custom

import io.micronaut.core.annotation.AnnotatedElement
import io.micronaut.serde.config.naming.PropertyNamingStrategy

class SnakeCaseStrategy : PropertyNamingStrategy {

    override fun translate(element: AnnotatedElement): String = element.name
}
