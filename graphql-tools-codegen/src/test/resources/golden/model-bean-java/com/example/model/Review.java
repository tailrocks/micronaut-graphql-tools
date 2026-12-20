package com.example.model;

import io.micronaut.core.annotation.Introspected;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Introspected
public final class Review {
    private String body;

    public final String getBody() {
        return this.body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Review that)) {
            return false;
        }
        return Objects.equals(this.body, that.body);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.body);
    }

    @Override
    public String toString() {
        return "Review{" + "body=" + this.body + "}";
    }
}
