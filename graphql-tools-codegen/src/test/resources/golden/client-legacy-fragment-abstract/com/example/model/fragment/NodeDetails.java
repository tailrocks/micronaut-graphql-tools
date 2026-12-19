package com.example.model.fragment;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.graphql.tools.client.OtherType;
import io.micronaut.serde.annotation.Serdeable;
import javax.annotation.processing.Generated;

/**
 * A fragment, shared by every operation that spreads it: it is read from the object of the selection that spreads it.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        property = "__typename",
        visible = true,
        defaultImpl = NodeDetails.AsNode.class
)
@JsonSubTypes({
        @JsonSubTypes.Type(value = NodeDetails.AsBook.class, name = "Book"),
        @JsonSubTypes.Type(value = NodeDetails.AsAuthor.class, name = "Author")
})
public sealed interface NodeDetails permits NodeDetails.AsBook, NodeDetails.AsAuthor, NodeDetails.AsNode {
    String __typename();

    String id();

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    record AsBook(
            String __typename,
            String id,
            String title,
            Author author
    ) implements NodeDetails {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    record Author(
            String __typename,
            String name
    ) {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    record AsAuthor(
            String __typename,
            String id,
            String name
    ) implements NodeDetails {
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
    ) implements NodeDetails, OtherType {
    }
}
