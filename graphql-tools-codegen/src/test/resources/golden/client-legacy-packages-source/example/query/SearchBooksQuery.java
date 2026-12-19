package example.query;

import com.fasterxml.jackson.annotation.JsonInclude;
import example.type.BookFilter;
import example.type.Genre;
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
 * The request of the query {@code SearchBooks}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class SearchBooksQuery implements OperationDescriptor<SearchBooksQuery.Variables, SearchBooksQuery.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "SearchBooks";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "query SearchBooks($filter:BookFilter){__typename books(filter:$filter){__typename id title genre}}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "b9b0fb1d026b8fefee292ffc70ad5413e902e56024935a107613d0687f5ae0e2";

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

    public SearchBooksQuery(Variables variables) {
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
        return this == other || other instanceof SearchBooksQuery that && variables.equals(that.variables);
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
     * The builder of {@link SearchBooksQuery}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private InputValue<BookFilter> filter = InputValue.omitted();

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
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public SearchBooksQuery build() {
            return new SearchBooksQuery(new Variables(filter));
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
            String id,
            String title,
            Genre genre
    ) {
    }

    /**
     * The variables of the operation {@code SearchBooks}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            @NonNull InputValue<BookFilter> filter
    ) {
        public Variables(@NonNull InputValue<BookFilter> filter) {
            this.filter = filter == null ? InputValue.omitted() : filter;
        }
    }
}
