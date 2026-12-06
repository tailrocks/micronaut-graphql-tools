package example;

import io.micronaut.serde.annotation.Serdeable;

@Serdeable.Deserializable(as = ConcreteBook.class)
public abstract class BookResult {
}
