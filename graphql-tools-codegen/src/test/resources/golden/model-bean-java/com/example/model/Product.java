package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.List;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * An item that is for sale.
 */
@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Product implements Node, SearchResult {
    private String id;

    private String name;

    private @Nullable String nickname;

    private int stars;

    private boolean active;

    private @Nullable Integer maybeStars;

    private List<String> tags;

    private @Nullable List<@Nullable String> aliases;

    private Color color;

    private @Nullable String oldName;

    private List<Node> children;

    public final String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    /**
     * The display name.
     */
    public final String getName() {
        return this.name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public final @Nullable String getNickname() {
        return this.nickname;
    }

    public void setNickname(@Nullable String nickname) {
        this.nickname = nickname;
    }

    public final int getStars() {
        return this.stars;
    }

    public void setStars(int stars) {
        this.stars = stars;
    }

    public final boolean getActive() {
        return this.active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public final @Nullable Integer getMaybeStars() {
        return this.maybeStars;
    }

    public void setMaybeStars(@Nullable Integer maybeStars) {
        this.maybeStars = maybeStars;
    }

    public final List<String> getTags() {
        return this.tags;
    }

    public void setTags(List<String> tags) {
        this.tags = tags;
    }

    public final @Nullable List<@Nullable String> getAliases() {
        return this.aliases;
    }

    public void setAliases(@Nullable List<@Nullable String> aliases) {
        this.aliases = aliases;
    }

    public final Color getColor() {
        return this.color;
    }

    public void setColor(Color color) {
        this.color = color;
    }

    /**
     * @deprecated Use name.
     */
    @Deprecated
    public final @Nullable String getOldName() {
        return this.oldName;
    }

    @Deprecated
    public void setOldName(@Nullable String oldName) {
        this.oldName = oldName;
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
        if (!(other instanceof Product that)) {
            return false;
        }
        return Objects.equals(this.id, that.id) && Objects.equals(this.name, that.name) && Objects.equals(this.nickname, that.nickname) && Objects.equals(this.stars, that.stars) && Objects.equals(this.active, that.active) && Objects.equals(this.maybeStars, that.maybeStars) && Objects.equals(this.tags, that.tags) && Objects.equals(this.aliases, that.aliases) && Objects.equals(this.color, that.color) && Objects.equals(this.oldName, that.oldName) && Objects.equals(this.children, that.children);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.name, this.nickname, this.stars, this.active, this.maybeStars, this.tags, this.aliases, this.color, this.oldName, this.children);
    }

    @Override
    public String toString() {
        return "Product{" + "id=" + this.id + ", name=" + this.name + ", nickname=" + this.nickname + ", stars=" + this.stars + ", active=" + this.active + ", maybeStars=" + this.maybeStars + ", tags=" + this.tags + ", aliases=" + this.aliases + ", color=" + this.color + ", oldName=" + this.oldName + ", children=" + this.children + "}";
    }
}
