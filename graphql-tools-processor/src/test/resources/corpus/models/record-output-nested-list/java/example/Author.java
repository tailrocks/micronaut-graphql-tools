package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public record Author(String name) {
}
