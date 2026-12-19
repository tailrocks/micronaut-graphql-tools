package com.example.model.fragment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.serde.annotation.Serdeable;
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
public record LibraryParts(
        String name,
        LibraryParts. @Nullable Featured featured
) {
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonTypeInfo(
            use = JsonTypeInfo.Id.NAME,
            property = "__typename",
            visible = true,
            defaultImpl = AsSearchResult.class
    )
    @JsonSubTypes(@JsonSubTypes.Type(value = AsBook.class, name = "Book"))
    public sealed interface Featured permits AsBook, AsSearchResult {
        String __typename();
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    public record AsBook(
            String __typename,
            int pages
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
    public record AsSearchResult(
            String __typename
    ) implements Featured, OtherType {
    }
}
