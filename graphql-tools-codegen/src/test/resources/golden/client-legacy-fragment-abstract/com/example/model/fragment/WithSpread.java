package com.example.model.fragment;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.graphql.tools.client.internal.FragmentReads;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Singleton;
import java.io.IOException;
import javax.annotation.processing.Generated;

/**
 * A fragment, shared by every operation that spreads it: it is read from the object of the selection that spreads it.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable.Serializable
@Serdeable.Deserializable(
        using = WithSpread.Reader.class
)
@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        property = "__typename",
        visible = true,
        defaultImpl = WithSpread.AsNode.class
)
@JsonSubTypes(@JsonSubTypes.Type(value = WithSpread.AsBook.class, name = "Book"))
public sealed interface WithSpread permits WithSpread.AsBook, WithSpread.AsNode {
    String __typename();

    String id();

    @Singleton
    final class Reader implements Deserializer<WithSpread> {
        private final JsonMapper mapper;

        Reader(JsonMapper mapper) {
            this.mapper = mapper;
        }

        @Override
        public WithSpread deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super WithSpread> type) throws IOException {
            JsonNode node = decoder.decodeNode();
            JsonNode typename = node.get("__typename");
            String name = typename != null && typename.isString() ? typename.getStringValue() : "";
            if (name.equals("Book")) {
                return mapper.readValueFromTree(node, Argument.of(AsBook.class));
            }
            return mapper.readValueFromTree(node, Argument.of(AsNode.class));
        }
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = AsBook.Reader.class
    )
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    record AsBook(
            String __typename,
            String id,
            int pages,
            @JsonIgnore AsBook.Fragments fragments
    ) implements WithSpread {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        @JsonIgnoreProperties(
                ignoreUnknown = true
        )
        record Wire(
                String __typename,
                String id,
                int pages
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
                BookBits fragment0 = scope.value(BookBits.class, () -> mapper.readValueFromTree(node, Argument.of(BookBits.class)));
                return new AsBook(wire.__typename(), wire.id(), wire.pages(), new Fragments(fragment0));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                BookBits bookBits
        ) {
        }
    }

    /**
     * The object types that the selection does not name; the field {@code __typename} holds the name of the type.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    record AsNode(
            String __typename,
            String id
    ) implements WithSpread, OtherType {
    }
}
