package example;

import io.micronaut.core.annotation.Introspected;

@Introspected
public record Timeout(String reason, int seconds) implements Failure {
}
