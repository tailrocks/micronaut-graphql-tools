package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public record Square(String name, double side) implements Shape {
}
