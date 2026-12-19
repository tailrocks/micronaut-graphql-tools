package com.example.model.type;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.serde.annotation.Serdeable;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

@Generated("io.micronaut.graphql.tools.codegen")
@Serdeable
@JsonInclude(JsonInclude.Include.NON_ABSENT)
public record MIxedInput(
        @NonNull InputValue<String> title
) {
    public MIxedInput(@NonNull InputValue<String> title) {
        this.title = title == null ? InputValue.omitted() : title;
    }

    /**
     * Returns a new builder, which leaves every position that may be left out omitted.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * The builder of {@link MIxedInput}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private InputValue<String> title = InputValue.omitted();

        private Builder() {
        }

        /**
         * Sends the value of {@code title}; null sends an explicit null.
         */
        public Builder title(@Nullable String title) {
            this.title = InputValue.ofNullable(title);
            return this;
        }

        /**
         * Sets {@code title} to a value, to an explicit null, or back to omitted.
         */
        public Builder titleInput(InputValue<String> title) {
            this.title = Objects.requireNonNull(title, "title");
            return this;
        }

        /**
         * Sends the value of {@code title} when it is not null, and changes nothing when it is null.
         */
        public Builder titleIfNotNull(@Nullable String title) {
            if (title != null) {
                this.title = InputValue.of(title);
            }
            return this;
        }

        /**
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public MIxedInput build() {
            return new MIxedInput(title);
        }
    }
}
