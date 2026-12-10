package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public record Denied(String reason) implements Failure {
}
