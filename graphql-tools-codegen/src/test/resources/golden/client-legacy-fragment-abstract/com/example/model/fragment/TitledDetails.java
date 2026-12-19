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
        defaultImpl = TitledDetails.AsNode.class
)
@JsonSubTypes({
        @JsonSubTypes.Type(value = TitledDetails.AsTitled.class, name = "Book"),
        @JsonSubTypes.Type(value = TitledDetails.AsMagazine.class, name = "Magazine")
})
public sealed interface TitledDetails permits TitledDetails.AsTitled, TitledDetails.AsMagazine, TitledDetails.AsNode {
    String __typename();

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    record AsTitled(
            String __typename,
            String title
    ) implements TitledDetails {
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonIgnoreProperties(
            ignoreUnknown = true
    )
    record AsMagazine(
            String __typename,
            String title,
            int issue
    ) implements TitledDetails {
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
            String __typename
    ) implements TitledDetails, OtherType {
    }
}
