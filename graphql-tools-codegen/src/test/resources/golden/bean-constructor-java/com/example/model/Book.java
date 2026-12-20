package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Book {
    private String id;

    private String title;

    private @Nullable Integer rating;

    public Book() {
    }

    public Book(String id, String title, @Nullable Integer rating) {
        this.id = id;
        this.title = title;
        this.rating = rating;
    }

    public final String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public final String getTitle() {
        return this.title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public final @Nullable Integer getRating() {
        return this.rating;
    }

    public void setRating(@Nullable Integer rating) {
        this.rating = rating;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Book that)) {
            return false;
        }
        return Objects.equals(this.id, that.id) && Objects.equals(this.title, that.title) && Objects.equals(this.rating, that.rating);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.title, this.rating);
    }

    @Override
    public String toString() {
        return "Book{" + "id=" + this.id + ", title=" + this.title + ", rating=" + this.rating + "}";
    }
}
