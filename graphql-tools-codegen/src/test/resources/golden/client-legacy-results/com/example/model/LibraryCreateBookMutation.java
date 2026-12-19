package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.serde.annotation.Serdeable;
import java.util.List;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The request of the mutation {@code LibraryCreateBook}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class LibraryCreateBookMutation implements OperationDescriptor<LibraryCreateBookMutation.Variables, LibraryCreateBookMutation.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "LibraryCreateBook";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "mutation LibraryCreateBook($input:BookInput!){__typename createBook(input:$input){__typename data{__typename id title genre subtitle}error{__typename ...on ValidationError{validationErrorCode message fields{__typename field message}}...on BookNotFound{message id}}}}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "20033a85e7283293bc38ebc13e5ffd05ddf1abff25e384dd9ad148443036ad51";

    /**
     * The kind of the operation.
     */
    public static final OperationType TYPE = OperationType.MUTATION;

    /**
     * The type of the payload: the value of the root field when the operation selects one, and the {@code data} object otherwise.
     */
    public static final Argument<Data> RESULT = Argument.of(Data.class);

    /**
     * The type that the {@code data} object of the response is read as.
     */
    public static final Argument<Data> DATA = RESULT;

    private final Variables variables;

    public LibraryCreateBookMutation(Variables variables) {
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
        return this == other || other instanceof LibraryCreateBookMutation that && variables.equals(that.variables);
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
     * The builder of {@link LibraryCreateBookMutation}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private BookInput input;

        private Builder() {
        }

        /**
         * Sets the value of the required position {@code input}.
         */
        public Builder input(BookInput input) {
            this.input = input;
            return this;
        }

        /**
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public LibraryCreateBookMutation build() {
            if (input == null) {
                throw new IllegalStateException("The required field LibraryCreateBookMutation.input is not set, or is null");
            }
            return new LibraryCreateBookMutation(new Variables(input));
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonTypeInfo(
            use = JsonTypeInfo.Id.NAME,
            property = "__typename",
            visible = true,
            defaultImpl = AsBookError.class
    )
    @JsonSubTypes({
            @JsonSubTypes.Type(value = AsValidationError.class, name = "ValidationError"),
            @JsonSubTypes.Type(value = AsBookNotFound.class, name = "BookNotFound")
    })
    public sealed interface Error permits AsValidationError, AsBookNotFound, AsBookError {
        String __typename();
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data(
            String __typename,
            CreateBook createBook
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record CreateBook(
            String __typename,
            @Nullable Data1 data,
            @Nullable Error error
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data1(
            String __typename,
            String id,
            String title,
            Genre genre,
            @Nullable String subtitle
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record AsValidationError(
            String __typename,
            ValidationErrorCode validationErrorCode,
            String message,
            List<Field> fields
    ) implements Error {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Field(
            String __typename,
            String field,
            String message
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record AsBookNotFound(
            String __typename,
            String message,
            String id
    ) implements Error {
    }

    /**
     * The object types that the selection does not name; the field {@code __typename} holds the name of the type.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record AsBookError(
            String __typename
    ) implements Error, OtherType {
    }

    /**
     * The variables of the operation {@code LibraryCreateBook}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            BookInput input
    ) {
    }
}
