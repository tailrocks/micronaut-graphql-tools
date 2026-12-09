package example;

import io.micronaut.serde.annotation.Serdeable;

@Serdeable.Deserializable(as = ConcreteBookHit.class)
public abstract class BookHit implements Hit {
}
