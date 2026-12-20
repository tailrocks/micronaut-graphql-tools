package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.List;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Folder implements Node, SearchResult {
    private String id;

    private List<Node> children;

    public final String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public final List<Node> getChildren() {
        return this.children;
    }

    public void setChildren(List<Node> children) {
        this.children = children;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Folder that)) {
            return false;
        }
        return Objects.equals(this.id, that.id) && Objects.equals(this.children, that.children);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.children);
    }

    @Override
    public String toString() {
        return "Folder{" + "id=" + this.id + ", children=" + this.children + "}";
    }
}
