package com.example.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.serde.annotation.Serdeable;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The request of the query {@code LibraryNode}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class LibraryNodeQuery implements OperationDescriptor<LibraryNodeQuery.Variables, LibraryNodeQuery.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "LibraryNode";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "query LibraryNode($id:ID!){__typename node(id:$id){__typename id ...on Book{title genre}...on Author{name}}}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "c9f8795077d8e02c76e5ebda036433b260043dbdfd30598ec61f8556118831cf";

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

    public LibraryNodeQuery(Variables variables) {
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
        return this == other || other instanceof LibraryNodeQuery that && variables.equals(that.variables);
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
     * The builder of {@link LibraryNodeQuery}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private String id;

        private Builder() {
        }

        /**
         * Sets the value of the required position {@code id}.
         */
        public Builder id(String id) {
            this.id = id;
            return this;
        }

        /**
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public LibraryNodeQuery build() {
            if (id == null) {
                throw new IllegalStateException("The required field LibraryNodeQuery.id is not set, or is null");
            }
            return new LibraryNodeQuery(new Variables(id));
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonTypeInfo(
            use = JsonTypeInfo.Id.NAME,
            property = "__typename",
            visible = true,
            defaultImpl = AsNode.class
    )
    @JsonSubTypes({
            @JsonSubTypes.Type(value = AsBook.class, name = "Book"),
            @JsonSubTypes.Type(value = AsAuthor.class, name = "Author")
    })
    public sealed interface Node permits AsBook, AsAuthor, AsNode {
        String __typename();

        String id();
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data(
            String __typename,
            @Nullable Node node
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record AsBook(
            String __typename,
            String id,
            String title,
            Genre genre
    ) implements Node {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record AsAuthor(
            String __typename,
            String id,
            String name
    ) implements Node {
    }

    /**
     * The object types that the selection does not name; the field {@code __typename} holds the name of the type.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record AsNode(
            String __typename,
            String id
    ) implements Node, OtherType {
    }

    /**
     * The variables of the operation {@code LibraryNode}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            String id
    ) {
    }
}
