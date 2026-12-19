package com.example.model;

import com.example.model.fragment.BookDetails;
import com.example.model.type.BookFilter;
import com.example.model.type.Genre;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.internal.FragmentReads;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The request of the query {@code selectedBook}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class SelectedBookQuery implements OperationDescriptor<SelectedBookQuery.Variables, SelectedBookQuery.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "selectedBook";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "query selectedBook($filter:bookFilter,$genre:genre){__typename book(filter:$filter,genre:$genre){__typename ...bookDetails}} fragment bookDetails on Book {title ...bookParts} fragment bookParts on Book {genre}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "4ac23547d678cb17f5eba80dc45af8b22db2aac3a263483757eb4ff3f47359c5";

    /**
     * The kind of the operation.
     */
    public static final OperationType TYPE = OperationType.QUERY;

    /**
     * The type of the payload: the value of the root field when the operation selects one, and the {@code data} object otherwise.
     */
    public static final Argument<Data> RESULT = Argument.of(Data.class);

    /**
     * The type that the {@code data} object of the response is read as.
     */
    public static final Argument<Data> DATA = RESULT;

    private final Variables variables;

    public SelectedBookQuery(Variables variables) {
        this.variables = Objects.requireNonNull(variables, "variables");
    }

    /**
     * The variables of this request.
     */
    @Override
    public Variables getVariables() {
        return variables;
    }

    /**
     * The name of the operation.
     */
    @Override
    public String getName() {
        return NAME;
    }

    /**
     * The document of the operation.
     */
    @Override
    public String getDocument() {
        return DOCUMENT;
    }

    /**
     * The hash of the document.
     */
    @Override
    public String getHash() {
        return HASH;
    }

    /**
     * The kind of the operation.
     */
    @Override
    public OperationType getKind() {
        return TYPE;
    }

    /**
     * The type of the result.
     */
    @Override
    public Argument<Data> getResultType() {
        return RESULT;
    }

    /**
     * The response key of the one root field that the operation selects, or null when it selects more than one.
     */
    @Override
    public @Nullable String getRootField() {
        return null;
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof SelectedBookQuery that && variables.equals(that.variables);
    }

    @Override
    public int hashCode() {
        return variables.hashCode();
    }

    @Override
    public String toString() {
        return NAME + variables;
    }

    /**
     * Returns a new builder, which leaves every position that may be left out omitted.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * The builder of {@link SelectedBookQuery}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private InputValue<BookFilter> filter = InputValue.omitted();

        private InputValue<Genre> genre = InputValue.omitted();

        private Builder() {
        }

        /**
         * Sends the value of {@code filter}; null sends an explicit null.
         */
        public Builder filter(@Nullable BookFilter filter) {
            this.filter = InputValue.ofNullable(filter);
            return this;
        }

        /**
         * Sets {@code filter} to a value, to an explicit null, or back to omitted.
         */
        public Builder filterInput(InputValue<BookFilter> filter) {
            this.filter = Objects.requireNonNull(filter, "filter");
            return this;
        }

        /**
         * Sends the value of {@code filter} when it is not null, and changes nothing when it is null.
         */
        public Builder filterIfNotNull(@Nullable BookFilter filter) {
            if (filter != null) {
                this.filter = InputValue.of(filter);
            }
            return this;
        }

        /**
         * Sends the value of {@code genre}; null sends an explicit null.
         */
        public Builder genre(@Nullable Genre genre) {
            this.genre = InputValue.ofNullable(genre);
            return this;
        }

        /**
         * Sets {@code genre} to a value, to an explicit null, or back to omitted.
         */
        public Builder genreInput(InputValue<Genre> genre) {
            this.genre = Objects.requireNonNull(genre, "genre");
            return this;
        }

        /**
         * Sends the value of {@code genre} when it is not null, and changes nothing when it is null.
         */
        public Builder genreIfNotNull(@Nullable Genre genre) {
            if (genre != null) {
                this.genre = InputValue.of(genre);
            }
            return this;
        }

        /**
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public SelectedBookQuery build() {
            return new SelectedBookQuery(new Variables(filter, genre));
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data(
            String __typename,
            @Nullable Book book
    ) {
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = Book.Reader.class
    )
    public record Book(
            String __typename,
            String title,
            @Nullable Genre genre,
            @JsonIgnore Book.Fragments fragments
    ) {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        record Wire(
                String __typename,
                String title,
                @Nullable Genre genre
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<Book> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public Book deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super Book> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                return FragmentReads.once(node, scope -> read(node, scope));
            }

            private Book read(JsonNode node, FragmentReads.Scope scope) throws IOException {
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                BookDetails fragment0 = scope.spread(BookDetails.class, () -> mapper.readValueFromTree(node, Argument.of(BookDetails.class)));
                return new Book(wire.__typename(), wire.title(), wire.genre(), new Fragments(fragment0));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                BookDetails bookDetails
        ) {
        }
    }

    /**
     * The variables of the operation {@code selectedBook}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            @NonNull InputValue<BookFilter> filter,
            @NonNull InputValue<Genre> genre
    ) {
        public Variables(@NonNull InputValue<BookFilter> filter, @NonNull InputValue<Genre> genre) {
            this.filter = filter == null ? InputValue.omitted() : filter;
            this.genre = genre == null ? InputValue.omitted() : genre;
        }
    }
}
