package example

import io.micronaut.serde.annotation.Serdeable

@Serdeable.Deserializable(as = ConcreteBook)
abstract class BookResult {
}
