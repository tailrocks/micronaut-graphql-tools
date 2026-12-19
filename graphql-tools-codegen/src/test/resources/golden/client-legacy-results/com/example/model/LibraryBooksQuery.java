package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.serde.annotation.Serdeable;
import java.util.List;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The request of the query {@code LibraryBooks}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class LibraryBooksQuery implements OperationDescriptor<LibraryBooksQuery.Variables, LibraryBooksQuery.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "LibraryBooks";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "query LibraryBooks($genre:Genre){__typename books(genre:$genre){__typename title genre}}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "7ccbf6218e050b8c0bd9a4f46563bf4873381d6bc6692443ceb3be8fa8102582";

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

    public LibraryBooksQuery(Variables variables) {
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
        return this == other || other instanceof LibraryBooksQuery that && variables.equals(that.variables);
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
     * The builder of {@link LibraryBooksQuery}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private InputValue<Genre> genre = InputValue.omitted();

        private Builder() {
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
        public LibraryBooksQuery build() {
            return new LibraryBooksQuery(new Variables(genre));
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data(
            String __typename,
            List<Book> books
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Book(
            String __typename,
            String title,
            Genre genre
    ) {
    }

    /**
     * The variables of the operation {@code LibraryBooks}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            @NonNull InputValue<Genre> genre
    ) {
        public Variables(@NonNull InputValue<Genre> genre) {
            this.genre = genre == null ? InputValue.omitted() : genre;
        }
    }
}
