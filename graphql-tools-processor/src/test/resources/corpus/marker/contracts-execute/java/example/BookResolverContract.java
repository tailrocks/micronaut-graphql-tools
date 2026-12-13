package example;

import io.micronaut.graphql.tools.resolver.TypeResolver;

public interface BookResolverContract extends TypeResolver<Book> {

    String summary(Book book);

}
