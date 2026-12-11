package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public record Circle(String name, double radius) implements Shape {
}
