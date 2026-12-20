package com.example.model;

import com.example.model.fragment.NodeDetails;
import com.example.model.fragment.NodeId;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.OtherType;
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
 * The request of the query {@code FindNode}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class FindNodeQuery implements OperationDescriptor<FindNodeQuery.Variables, FindNodeQuery.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "FindNode";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "query FindNode($id:ID!){__typename node(id:$id){__typename ...NodeDetails ...NodeId}} fragment NodeDetails on Node {__typename id ...on Book{title author{__typename name}}...on Author{name}} fragment NodeId on Node {__typename id}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "9c52a03d91567781b73b72463e93614a8b760999455f95f5d6f451043e6d4509";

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

    public FindNodeQuery(Variables variables) {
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
        return this == other || other instanceof FindNodeQuery that && variables.equals(that.variables);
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
     * The builder of {@link FindNodeQuery}: reusable and not thread-safe, and {@code build()} does not reset it.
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
        public FindNodeQuery build() {
            if (id == null) {
                throw new IllegalStateException("The required field FindNodeQuery.id is not set, or is null");
            }
            return new FindNodeQuery(new Variables(id));
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = Node.Reader.class
    )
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

        @Singleton
        final class Reader implements Deserializer<Node> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public Node deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super Node> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                JsonNode typename = node.get("__typename");
                String name = typename != null && typename.isString() ? typename.getStringValue() : "";
                if (name.equals("Book")) {
                    return mapper.readValueFromTree(node, Argument.of(AsBook.class));
                }
                if (name.equals("Author")) {
                    return mapper.readValueFromTree(node, Argument.of(AsAuthor.class));
                }
                return mapper.readValueFromTree(node, Argument.of(AsNode.class));
            }
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data(
            String __typename,
            @Nullable Node node
    ) {
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = AsBook.Reader.class
    )
    public record AsBook(
            String __typename,
            String id,
            String title,
            Author author,
            @JsonIgnore AsBook.Fragments fragments
    ) implements Node {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        record Wire(
                String __typename,
                String id,
                String title,
                Author author
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<AsBook> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public AsBook deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super AsBook> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                return FragmentReads.once(node, scope -> read(node, scope));
            }

            private AsBook read(JsonNode node, FragmentReads.Scope scope) throws IOException {
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                NodeDetails fragment0 = scope.spread(NodeDetails.class, () -> mapper.readValueFromTree(node, Argument.of(NodeDetails.class)));
                NodeId fragment1 = scope.value(NodeId.class, () -> mapper.readValueFromTree(node, Argument.of(NodeId.class)));
                return new AsBook(wire.__typename(), wire.id(), wire.title(), wire.author(), new Fragments(fragment0, fragment1));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                NodeDetails nodeDetails,
                NodeId nodeId
        ) {
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Author(
            String __typename,
            String name
    ) {
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = AsAuthor.Reader.class
    )
    public record AsAuthor(
            String __typename,
            String id,
            String name,
            @JsonIgnore AsAuthor.Fragments fragments
    ) implements Node {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        record Wire(
                String __typename,
                String id,
                String name
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<AsAuthor> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public AsAuthor deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super AsAuthor> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                return FragmentReads.once(node, scope -> read(node, scope));
            }

            private AsAuthor read(JsonNode node, FragmentReads.Scope scope) throws IOException {
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                NodeDetails fragment0 = scope.spread(NodeDetails.class, () -> mapper.readValueFromTree(node, Argument.of(NodeDetails.class)));
                NodeId fragment1 = scope.value(NodeId.class, () -> mapper.readValueFromTree(node, Argument.of(NodeId.class)));
                return new AsAuthor(wire.__typename(), wire.id(), wire.name(), new Fragments(fragment0, fragment1));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                NodeDetails nodeDetails,
                NodeId nodeId
        ) {
        }
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     * The object types that the selection does not name; the field {@code __typename} holds the name of the type.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = AsNode.Reader.class
    )
    public record AsNode(
            String __typename,
            String id,
            @JsonIgnore AsNode.Fragments fragments
    ) implements Node, OtherType {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        record Wire(
                String __typename,
                String id
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<AsNode> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public AsNode deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super AsNode> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                return FragmentReads.once(node, scope -> read(node, scope));
            }

            private AsNode read(JsonNode node, FragmentReads.Scope scope) throws IOException {
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                NodeDetails fragment0 = scope.spread(NodeDetails.class, () -> mapper.readValueFromTree(node, Argument.of(NodeDetails.class)));
                NodeId fragment1 = scope.value(NodeId.class, () -> mapper.readValueFromTree(node, Argument.of(NodeId.class)));
                return new AsNode(wire.__typename(), wire.id(), new Fragments(fragment0, fragment1));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                NodeDetails nodeDetails,
                NodeId nodeId
        ) {
        }
    }

    /**
     * The variables of the operation {@code FindNode}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            String id
    ) {
    }
}
