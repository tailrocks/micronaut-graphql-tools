package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A book.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Book implements Node {
    private String id;

    private String title;

    private @Nullable String subtitle;

    private int pages;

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

    public final @Nullable String getSubtitle() {
        return this.subtitle;
    }

    public void setSubtitle(@Nullable String subtitle) {
        this.subtitle = subtitle;
    }

    public final int getPages() {
        return this.pages;
    }

    public void setPages(int pages) {
        this.pages = pages;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Book that)) {
            return false;
        }
        return Objects.equals(this.id, that.id) && Objects.equals(this.title, that.title) && Objects.equals(this.subtitle, that.subtitle) && Objects.equals(this.pages, that.pages);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.title, this.subtitle, this.pages);
    }

    @Override
    public String toString() {
        return "Book{" + "id=" + this.id + ", title=" + this.title + ", subtitle=" + this.subtitle + ", pages=" + this.pages + "}";
    }
}
