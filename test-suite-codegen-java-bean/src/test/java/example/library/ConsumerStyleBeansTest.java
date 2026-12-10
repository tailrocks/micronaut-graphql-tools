/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package example.library;

import example.generated.model.Author;
import example.generated.model.Book;
import example.generated.model.BookInput;
import example.generated.model.Genre;
import io.micronaut.context.ApplicationContext;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.input.ArgumentValue;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

// The way application code uses the generated beans (modelStyle BEAN, beanConstructor ALL_ARGS, inputStyle BEAN): an object model by its
// all-args constructor or by the no-arg constructor and its setters, and an input by its setters, handed to a resolver.
class ConsumerStyleBeansTest {

    private ApplicationContext context;

    @BeforeEach
    void start() {
        context = ApplicationContext.run();
    }

    @AfterEach
    void stop() {
        context.close();
    }

    @Test
    void anObjectModelIsBuiltByItsAllArgsConstructorOrBySetters() {
        Author author = new Author();
        author.setId("a9");
        author.setName("Zed");
        Book byConstructor = new Book("b9", "Orbits", null, Genre.SCIENCE, author, 2001);
        Book bySetters = new Book();
        bySetters.setId("b9");
        bySetters.setTitle("Orbits");
        bySetters.setGenre(Genre.SCIENCE);
        bySetters.setAuthor(author);
        bySetters.setYear(2001);

        assertEquals(byConstructor, bySetters);
        assertEquals("Orbits", byConstructor.getTitle());
        assertNull(byConstructor.getSubtitle());
        assertEquals(2001, byConstructor.getYear());
    }

    @Test
    void anInputBuiltBySettersIsHandedToAResolver() {
        BookInput input = new BookInput();
        input.setTitle("Tides");
        input.setSubtitle(ArgumentValue.ofNullable("A study"));
        input.setGenre(Genre.SCIENCE);
        input.setAuthorId("a2");
        input.setYear(1999);

        Book added = context.getBean(BookResolvers.Mutations.class).addBook(input);

        assertEquals("Tides", added.getTitle());
        assertEquals("A study", added.getSubtitle());
        assertEquals("Carl", added.getAuthor().getName());
    }

    @Test
    void anInputBuiltByItsAllArgsConstructorEqualsOneBuiltBySetters() {
        BookInput byConstructor = new BookInput("Tides", ArgumentValue.omitted(), Genre.SCIENCE, "a2", 1999);
        BookInput bySetters = new BookInput();
        bySetters.setTitle("Tides");
        bySetters.setSubtitle(ArgumentValue.omitted());
        bySetters.setGenre(Genre.SCIENCE);
        bySetters.setAuthorId("a2");
        bySetters.setYear(1999);

        assertEquals(byConstructor, bySetters);
        assertEquals(byConstructor.hashCode(), bySetters.hashCode());
        bySetters.setYear(2000);
        assertNotEquals(byConstructor, bySetters);
    }

    @Test
    void theIntrospectionBuildsAnInputThroughTheAllArgsConstructorSoTheLibraryNeverCallsASetter() {
        BeanIntrospection<BookInput> introspection = BeanIntrospection.getIntrospection(BookInput.class);
        List<String> names = Arrays.stream(introspection.getConstructorArguments()).map(Argument::getName).toList();

        assertEquals(List.of("title", "subtitle", "genre", "authorId", "year"), names);
        assertEquals(new BookInput("Tides", ArgumentValue.omitted(), Genre.SCIENCE, "a2", 1999),
                introspection.instantiate("Tides", ArgumentValue.omitted(), Genre.SCIENCE, "a2", 1999));
        assertFalse(BookInput.class.isRecord());
    }
}
