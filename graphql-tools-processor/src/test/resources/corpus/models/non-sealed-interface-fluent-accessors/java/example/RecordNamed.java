package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public record RecordNamed(String name, int rank) implements Named {
}
