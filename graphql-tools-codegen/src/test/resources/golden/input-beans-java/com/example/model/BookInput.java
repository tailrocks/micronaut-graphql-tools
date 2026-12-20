package com.example.model;

import io.micronaut.core.annotation.Creator;
import io.micronaut.core.annotation.Introspected;
import java.util.List;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * A book to add.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class BookInput {
    private @Nullable String id;

    private String title;

    private int copies;

    private @Nullable List<String> tags;

    private @Nullable String note;

    private @Nullable String oldName;

    private @Nullable String secret;

    public BookInput() {
    }

    @Creator
    public BookInput(@Nullable String id, String title, int copies, @Nullable List<String> tags, @Nullable String note, @Nullable String oldName,
            @Nullable String secret) {
        this.id = id;
        this.title = title;
        this.copies = copies;
        this.tags = tags;
        this.note = note;
        this.oldName = oldName;
        this.secret = secret;
    }

    public final @Nullable String getId() {
        return this.id;
    }

    public void setId(@Nullable String id) {
        this.id = id;
    }

    public final String getTitle() {
        return this.title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    /**
     * How many copies.
     */
    public final int getCopies() {
        return this.copies;
    }

    public void setCopies(int copies) {
        this.copies = copies;
    }

    public final @Nullable List<String> getTags() {
        return this.tags;
    }

    public void setTags(@Nullable List<String> tags) {
        this.tags = tags;
    }

    public final @Nullable String getNote() {
        return this.note;
    }

    public void setNote(@Nullable String note) {
        this.note = note;
    }

    /**
     * @deprecated Use title.
     */
    @Deprecated
    public final @Nullable String getOldName() {
        return this.oldName;
    }

    @Deprecated
    public void setOldName(@Nullable String oldName) {
        this.oldName = oldName;
    }

    public final @Nullable String getSecret() {
        return this.secret;
    }

    public void setSecret(@Nullable String secret) {
        this.secret = secret;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BookInput that)) {
            return false;
        }
        return Objects.equals(this.id, that.id) && Objects.equals(this.title, that.title) && Objects.equals(this.copies, that.copies) && Objects.equals(this.tags, that.tags) && Objects.equals(this.note, that.note) && Objects.equals(this.oldName, that.oldName) && Objects.equals(this.secret, that.secret);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.title, this.copies, this.tags, this.note, this.oldName, this.secret);
    }

    @Override
    public String toString() {
        return "BookInput{" + "id=" + this.id + ", title=" + this.title + ", copies=" + this.copies + ", tags=" + this.tags + ", note=" + this.note + ", oldName=" + this.oldName + ", secret=" + this.secret + "}";
    }
}
