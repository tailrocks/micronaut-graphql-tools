package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Item implements Node {
    private String id;

    private String label;

    private boolean active;

    public final String getId() {
        return this.id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public final String getLabel() {
        return this.label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public final boolean getActive() {
        return this.active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Item that)) {
            return false;
        }
        return Objects.equals(this.id, that.id) && Objects.equals(this.label, that.label) && Objects.equals(this.active, that.active);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.label, this.active);
    }

    @Override
    public String toString() {
        return "Item{" + "id=" + this.id + ", label=" + this.label + ", active=" + this.active + "}";
    }
}
