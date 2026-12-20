package com.example.model;

import graphql.execution.DataFetcherResult;
import io.micronaut.core.annotation.Introspected;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Book implements Node {
    private String id;

    private DataFetcherResult<String> title;

    private DataFetcherResult<Integer> year;

    private DataFetcherResult<@Nullable String> subtitle;

    private DataFetcherResult<@Nullable Instant> added;

    private List<DataFetcherResult<Review>> reviews;

    private @Nullable List<DataFetcherResult<@Nullable String>> notes;

    public final String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public final DataFetcherResult<String> getTitle() {
        return this.title;
    }

    public void setTitle(DataFetcherResult<String> title) {
        this.title = title;
    }

    public final DataFetcherResult<Integer> getYear() {
        return this.year;
    }

    public void setYear(DataFetcherResult<Integer> year) {
        this.year = year;
    }

    public final DataFetcherResult<@Nullable String> getSubtitle() {
        return this.subtitle;
    }

    public void setSubtitle(DataFetcherResult<@Nullable String> subtitle) {
        this.subtitle = subtitle;
    }

    public final DataFetcherResult<@Nullable Instant> getAdded() {
        return this.added;
    }

    public void setAdded(DataFetcherResult<@Nullable Instant> added) {
        this.added = added;
    }

    public final List<DataFetcherResult<Review>> getReviews() {
        return this.reviews;
    }

    public void setReviews(List<DataFetcherResult<Review>> reviews) {
        this.reviews = reviews;
    }

    public final @Nullable List<DataFetcherResult<@Nullable String>> getNotes() {
        return this.notes;
    }

    public void setNotes(@Nullable List<DataFetcherResult<@Nullable String>> notes) {
        this.notes = notes;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Book that)) {
            return false;
        }
        return Objects.equals(this.id, that.id) && Objects.equals(this.title, that.title) && Objects.equals(this.year, that.year) && Objects.equals(this.subtitle, that.subtitle) && Objects.equals(this.added, that.added) && Objects.equals(this.reviews, that.reviews) && Objects.equals(this.notes, that.notes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.title, this.year, this.subtitle, this.added, this.reviews, this.notes);
    }

    @Override
    public String toString() {
        return "Book{" + "id=" + this.id + ", title=" + this.title + ", year=" + this.year + ", subtitle=" + this.subtitle + ", added=" + this.added + ", reviews=" + this.reviews + ", notes=" + this.notes + "}";
    }
}
