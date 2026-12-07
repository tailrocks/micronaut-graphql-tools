package example

import io.micronaut.serde.annotation.Serdeable

@Serdeable.Deserializable(as = ConcreteBookHit)
abstract class BookHit implements Hit {
}
