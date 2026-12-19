package example.type;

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
public record BookFilter(
        @NonNull InputValue<Genre> genre,
        @NonNull InputValue<String> titleContains
) {
    public BookFilter(@NonNull InputValue<Genre> genre, @NonNull InputValue<String> titleContains) {
        this.genre = genre == null ? InputValue.omitted() : genre;
        this.titleContains = titleContains == null ? InputValue.omitted() : titleContains;
    }

    /**
     * Returns a new builder, which leaves every position that may be left out omitted.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * The builder of {@link BookFilter}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private InputValue<Genre> genre = InputValue.omitted();

        private InputValue<String> titleContains = InputValue.omitted();

        private Builder() {
        }

        /**
         * Sends the value of {@code genre}; null sends an explicit null.
         */
        public Builder genre(@Nullable Genre genre) {
            this.genre = InputValue.ofNullable(genre);
            return this;
        }

        /**
         * Sets {@code genre} to a value, to an explicit null, or back to omitted.
         */
        public Builder genreInput(InputValue<Genre> genre) {
            this.genre = Objects.requireNonNull(genre, "genre");
            return this;
        }

        /**
         * Sends the value of {@code genre} when it is not null, and changes nothing when it is null.
         */
        public Builder genreIfNotNull(@Nullable Genre genre) {
            if (genre != null) {
                this.genre = InputValue.of(genre);
            }
            return this;
        }

        /**
         * Sends the value of {@code titleContains}; null sends an explicit null.
         */
        public Builder titleContains(@Nullable String titleContains) {
            this.titleContains = InputValue.ofNullable(titleContains);
            return this;
        }

        /**
         * Sets {@code titleContains} to a value, to an explicit null, or back to omitted.
         */
        public Builder titleContainsInput(InputValue<String> titleContains) {
            this.titleContains = Objects.requireNonNull(titleContains, "titleContains");
            return this;
        }

        /**
         * Sends the value of {@code titleContains} when it is not null, and changes nothing when it is null.
         */
        public Builder titleContainsIfNotNull(@Nullable String titleContains) {
            if (titleContains != null) {
                this.titleContains = InputValue.of(titleContains);
            }
            return this;
        }

        /**
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public BookFilter build() {
            return new BookFilter(genre, titleContains);
        }
    }
}
