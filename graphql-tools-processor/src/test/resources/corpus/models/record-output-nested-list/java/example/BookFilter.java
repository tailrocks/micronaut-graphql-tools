package example;

import io.micronaut.graphql.tools.annotation.GraphQLInput;

import java.util.List;

@GraphQLInput
public record BookFilter(String title, Integer minPages, List<String> tags) {
}
