package example

import io.micronaut.graphql.tools.annotation.GraphQLRootResolver
import jakarta.inject.Singleton
import jakarta.validation.ConstraintViolation
import jakarta.validation.ConstraintViolationException
import jakarta.validation.ElementKind
import jakarta.validation.Path

@Singleton
@GraphQLRootResolver
class Query {

    String invalid() {
        throw new ConstraintViolationException(
                [violation('must not be blank', [node('invalid', ElementKind.METHOD), node('book', ElementKind.PARAMETER), node('title', ElementKind.PROPERTY)]),
                 violation('must be positive', [node('invalid', ElementKind.METHOD), node('count', ElementKind.PARAMETER)])] as LinkedHashSet)
    }

    String invalidElements() {
        throw new ConstraintViolationException(
                [violation('plain', [node('m', ElementKind.METHOD), node('bag', ElementKind.PARAMETER), element('item', 1)]),
                 violation('bracketed', [node('m', ElementKind.METHOD), node('crate', ElementKind.PARAMETER), element('<crate item>', 2)]),
                 violation('built in', [node('m', ElementKind.METHOD), node('list', ElementKind.PARAMETER), element('<list element>', 0)])] as LinkedHashSet)
    }

    private static Path.Node element(String name, int index) {
        [getName: { name }, getKind: { ElementKind.CONTAINER_ELEMENT }, isInIterable: { true }, getIndex: { index }, getKey: { null }] as Path.Node
    }

    private static ConstraintViolation<?> violation(String message, List<Path.Node> nodes) {
        Path path = [iterator: { nodes.iterator() }] as Path
        [getMessage: { message }, getPropertyPath: { path }] as ConstraintViolation
    }

    private static Path.Node node(String name, ElementKind kind) {
        [getName: { name }, getKind: { kind }, isInIterable: { false }, getIndex: { null }, getKey: { null }] as Path.Node
    }

}
