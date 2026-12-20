package com.example.model.fragment;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.util.List;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A fragment, shared by every operation that spreads it: it is read from the object of the selection that spreads it.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonIgnoreProperties(
        ignoreUnknown = true
)
public record ShelfParts(
        String id,
        List<ShelfParts.Item> items,
        ShelfParts. @Nullable Owner1 owner,
        List<ShelfParts.Node> nodes,
        ShelfParts. @Nullable Node1 node,
        ShelfParts. @Nullable Featured featured
) {
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = Featured.Reader.class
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
    public sealed interface Featured permits AsItem, AsShelf, AsFound {
        String __typename();

        @Singleton
        final class Reader implements Deserializer<Featured> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public Featured deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super Featured> type) throws IOException {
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

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = Item.Reader.class
    )
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record Item(
            String __typename,
            String id,
            @Nullable Owner owner,
            String name,
            ItemParts. @Nullable Next next,
            List<ItemParts.Tag> tags,
            @JsonIgnore Item.Fragments fragments
    ) {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        @JsonIgnoreProperties(
                ignoreUnknown = true
        )
        record Wire(
                String __typename,
                String id,
                @Nullable Owner owner,
                String name,
                ItemParts. @Nullable Next next,
                List<ItemParts.Tag> tags
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<Item> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public Item deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super Item> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                ItemParts fragment0 = mapper.readValueFromTree(node, Argument.of(ItemParts.class));
                return new Item(wire.__typename(), wire.id(), wire.owner(), wire.name(), wire.next(), wire.tags(), new Fragments(fragment0));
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

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record Owner(
            String __typename,
            String name
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record Owner1(
            String __typename,
            String name
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record Node(
            String __typename,
            String id,
            @Nullable Next next
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record Next(
            String __typename,
            String id
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record Node1(
            String __typename,
            String id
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
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record AsItem(
            String __typename,
            String id,
            String name,
            ItemParts. @Nullable Next next,
            List<ItemParts.Tag> tags,
            @JsonIgnore AsItem.Fragments fragments
    ) implements Featured {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        @JsonIgnoreProperties(
                ignoreUnknown = true
        )
        record Wire(
                String __typename,
                String id,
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
                return new AsItem(wire.__typename(), wire.id(), wire.name(), wire.next(), wire.tags(), new Fragments(fragment0));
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

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record AsShelf(
            String __typename,
            String name
    ) implements Featured {
    }

    /**
     * The object types that the selection does not name; the field {@code __typename} holds the name of the type.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record AsFound(
            String __typename
    ) implements Featured, OtherType {
    }
}
