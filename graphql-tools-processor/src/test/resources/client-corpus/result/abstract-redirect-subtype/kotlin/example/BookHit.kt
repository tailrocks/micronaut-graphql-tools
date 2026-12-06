package example

import io.micronaut.serde.annotation.Serdeable

@Serdeable.Deserializable(`as` = ConcreteBookHit::class)
abstract class BookHit : Hit
