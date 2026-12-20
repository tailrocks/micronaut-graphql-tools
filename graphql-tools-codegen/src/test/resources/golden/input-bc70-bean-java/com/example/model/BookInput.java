package com.example.model;

import io.micronaut.core.annotation.Creator;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.graphql.tools.annotation.GraphQLField;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class BookInput {
    private String Title;

    private @Nullable String aB;

    public BookInput() {
    }

    @Creator
    public BookInput(String title, @Nullable String AB) {
        this.Title = title;
        this.aB = AB;
    }

    @GraphQLField("Title")
    public final String getTitle() {
        return this.Title;
    }

    public void setTitle(String Title) {
        this.Title = Title;
    }

    @GraphQLField("aB")
    public final @Nullable String getAB() {
        return this.aB;
    }

    public void setAB(@Nullable String aB) {
        this.aB = aB;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BookInput that)) {
            return false;
        }
        return Objects.equals(this.Title, that.Title) && Objects.equals(this.aB, that.aB);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.Title, this.aB);
    }

    @Override
    public String toString() {
        return "BookInput{" + "Title=" + this.Title + ", aB=" + this.aB + "}";
    }
}
