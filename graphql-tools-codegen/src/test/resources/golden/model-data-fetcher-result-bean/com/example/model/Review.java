package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Review {
    private int stars;

    public final int getStars() {
        return this.stars;
    }

    public void setStars(int stars) {
        this.stars = stars;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Review that)) {
            return false;
        }
        return Objects.equals(this.stars, that.stars);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.stars);
    }

    @Override
    public String toString() {
        return "Review{" + "stars=" + this.stars + "}";
    }
}
