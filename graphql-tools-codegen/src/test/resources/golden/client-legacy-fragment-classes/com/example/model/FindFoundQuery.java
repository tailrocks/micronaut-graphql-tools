package com.example.model;

import com.example.model.fragment.ItemParts;
import com.example.model.fragment.ShelfParts;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.util.List;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The request of the query {@code FindFound}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class FindFoundQuery implements OperationDescriptor<FindFoundQuery.Variables, FindFoundQuery.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "FindFound";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "query FindFound($text:String!){__typename find(text:$text){__typename ...on Item{...ItemParts}...on Shelf{...ShelfParts}}} fragment ItemParts on Item {name next{__typename id}tags{__typename label}} fragment ShelfParts on Shelf {id items{__typename id owner{__typename name}...ItemParts}owner{__typename name}nodes{__typename id next{__typename id}}node{__typename id}featured{__typename ...on Item{id ...ItemParts}...on Shelf{name}}}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "16b9ffc6da1c6cf75fd3d27fee0c7d6d10d9bcb240212926bbbb4f88327acb8d";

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

    public FindFoundQuery(Variables variables) {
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
        return this == other || other instanceof FindFoundQuery that && variables.equals(that.variables);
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
     * The builder of {@link FindFoundQuery}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private String text;

        private Builder() {
        }

        /**
         * Sets the value of the required position {@code text}.
         */
        public Builder text(String text) {
            this.text = text;
            return this;
        }

        /**
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public FindFoundQuery build() {
            if (text == null) {
                throw new IllegalStateException("The required field FindFoundQuery.text is not set, or is null");
            }
            return new FindFoundQuery(new Variables(text));
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = Find.Reader.class
    )
    @JsonTypeInfo(
            use = JsonTypeInfo.Id.NAME,
            property = "__typename",
            visible = true,
            defaultImpl = AsFound.class
    )
    @JsonSubTypes({
            @JsonSubTypes.Type(value = AsItem.class, name = "Item"),
            @JsonSubTypes.Type(value = AsShelf.class, name = "Shelf")
    })
    public sealed interface Find permits AsItem, AsShelf, AsFound {
        String __typename();

        @Singleton
        final class Reader implements Deserializer<Find> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public Find deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super Find> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                JsonNode typename = node.get("__typename");
                String name = typename != null && typename.isString() ? typename.getStringValue() : "";
                if (name.equals("Item")) {
                    return mapper.readValueFromTree(node, Argument.of(AsItem.class));
                }
                if (name.equals("Shelf")) {
                    return mapper.readValueFromTree(node, Argument.of(AsShelf.class));
                }
                return mapper.readValueFromTree(node, Argument.of(AsFound.class));
            }
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data(
            String __typename,
            List<Find> find
    ) {
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = AsItem.Reader.class
    )
    public record AsItem(
            String __typename,
            String name,
            ItemParts. @Nullable Next next,
            List<ItemParts.Tag> tags,
            @JsonIgnore AsItem.Fragments fragments
    ) implements Find {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        record Wire(
                String __typename,
                String name,
                ItemParts. @Nullable Next next,
                List<ItemParts.Tag> tags
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<AsItem> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public AsItem deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super AsItem> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                ItemParts fragment0 = mapper.readValueFromTree(node, Argument.of(ItemParts.class));
                return new AsItem(wire.__typename(), wire.name(), wire.next(), wire.tags(), new Fragments(fragment0));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                ItemParts itemParts
        ) {
        }
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = AsShelf.Reader.class
    )
    public record AsShelf(
            String __typename,
            String id,
            List<ShelfParts.Item> items,
            ShelfParts. @Nullable Owner1 owner,
            List<ShelfParts.Node> nodes,
            ShelfParts. @Nullable Node1 node,
            ShelfParts. @Nullable Featured featured,
            @JsonIgnore AsShelf.Fragments fragments
    ) implements Find {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        record Wire(
                String __typename,
                String id,
                List<ShelfParts.Item> items,
                ShelfParts. @Nullable Owner1 owner,
                List<ShelfParts.Node> nodes,
                ShelfParts. @Nullable Node1 node,
                ShelfParts. @Nullable Featured featured
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<AsShelf> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public AsShelf deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super AsShelf> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                ShelfParts fragment0 = mapper.readValueFromTree(node, Argument.of(ShelfParts.class));
                return new AsShelf(wire.__typename(), wire.id(), wire.items(), wire.owner(), wire.nodes(), wire.node(), wire.featured(), new Fragments(fragment0));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                ShelfParts shelfParts
        ) {
        }
    }

    /**
     * The object types that the selection does not name; the field {@code __typename} holds the name of the type.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record AsFound(
            String __typename
    ) implements Find, OtherType {
    }

    /**
     * The variables of the operation {@code FindFound}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            String text
    ) {
    }
}
