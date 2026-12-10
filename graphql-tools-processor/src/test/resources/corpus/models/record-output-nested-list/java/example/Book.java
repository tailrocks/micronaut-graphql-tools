package example;

import io.micronaut.core.annotation.Introspected;

import java.util.List;

@Introspected
public record Book(String title, int pages, Author author, List<String> tags) {
}
