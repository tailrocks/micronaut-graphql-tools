package example;

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver;
import jakarta.inject.Singleton;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import java.util.LinkedHashSet;
import java.util.List;

@Singleton
@GraphQLRootResolver
public class Query {

    public String invalid() {
        throw new ConstraintViolationException(new LinkedHashSet<>(List.of(
                Violations.violation("must not be blank", List.of(
                        Violations.node("invalid", ElementKind.METHOD), Violations.node("book", ElementKind.PARAMETER),
                        Violations.node("title", ElementKind.PROPERTY))),
                Violations.violation("must be positive", List.of(
                        Violations.node("invalid", ElementKind.METHOD), Violations.node("count", ElementKind.PARAMETER))))));
    }

    public String invalidElements() {
        throw new ConstraintViolationException(new LinkedHashSet<>(List.of(
                Violations.violation("plain", List.of(
                        Violations.node("m", ElementKind.METHOD), Violations.node("bag", ElementKind.PARAMETER),
                        Violations.element("item", 1))),
                Violations.violation("bracketed", List.of(
                        Violations.node("m", ElementKind.METHOD), Violations.node("crate", ElementKind.PARAMETER),
                        Violations.element("<crate item>", 2))),
                Violations.violation("built in", List.of(
                        Violations.node("m", ElementKind.METHOD), Violations.node("list", ElementKind.PARAMETER),
                        Violations.element("<list element>", 0))))));
    }

}
