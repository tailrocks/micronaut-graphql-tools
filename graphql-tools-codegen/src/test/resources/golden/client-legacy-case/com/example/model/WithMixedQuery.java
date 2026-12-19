package com.example.model;

import com.example.model.fragment.MIxedFragment;
import com.example.model.type.MIxedEnum;
import com.example.model.type.MIxedInput;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.core.type.Argument;
import io.micronaut.graphql.tools.client.InputValue;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.OperationType;
import io.micronaut.json.JsonMapper;
import io.micronaut.json.tree.JsonNode;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;
import jakarta.inject.Singleton;
import java.io.IOException;
import java.util.Objects;
import javax.annotation.processing.Generated;
import org.jspecify.annotations.Nullable;

/**
 * The request of the query {@code withMixed}: its document, its variables and the types of its result. It sends nothing.
 */
@Generated("io.micronaut.graphql.tools.codegen")
public final class WithMixedQuery implements OperationDescriptor<WithMixedQuery.Variables, WithMixedQuery.Data> {
    /**
     * The name of the operation.
     */
    public static final String NAME = "withMixed";

    /**
     * The document that is sent: the operation and the fragments it uses, with the field {@code __typename} added where a result needs it.
     */
    public static final String DOCUMENT = "query withMixed($input:mIxedInput,$kind:mIxedEnum){__typename mixedCase(input:$input,kind:$kind){__typename ...mIxedFragment}} fragment mIxedFragment on Book {title}";

    /**
     * The SHA-256 of the UTF-8 bytes of the document, as 64 hexadecimal digits.
     */
    public static final String HASH = "c38cad46cf5f3371f6ff5743964ff1e633022fb8edcf8d52f6ec03384feae68f";

    /**
     * The kind of the operation.
     */
    public static final OperationType TYPE = OperationType.QUERY;

    /**
     * The type of the payload: the value of the root field when the operation selects one, and the {@code data} object otherwise.
     */
    public static final Argument<Data> RESULT = Argument.of(Data.class);

    /**
     * The type that the {@code data} object of the response is read as.
     */
    public static final Argument<Data> DATA = RESULT;

    private final Variables variables;

    public WithMixedQuery(Variables variables) {
        this.variables = Objects.requireNonNull(variables, "variables");
    }

    /**
     * The variables of this request.
     */
    @Override
    public Variables getVariables() {
        return variables;
    }

    /**
     * The name of the operation.
     */
    @Override
    public String getName() {
        return NAME;
    }

    /**
     * The document of the operation.
     */
    @Override
    public String getDocument() {
        return DOCUMENT;
    }

    /**
     * The hash of the document.
     */
    @Override
    public String getHash() {
        return HASH;
    }

    /**
     * The kind of the operation.
     */
    @Override
    public OperationType getKind() {
        return TYPE;
    }

    /**
     * The type of the result.
     */
    @Override
    public Argument<Data> getResultType() {
        return RESULT;
    }

    /**
     * The response key of the one root field that the operation selects, or null when it selects more than one.
     */
    @Override
    public @Nullable String getRootField() {
        return null;
    }

    @Override
    public boolean equals(Object other) {
        return this == other || other instanceof WithMixedQuery that && variables.equals(that.variables);
    }

    @Override
    public int hashCode() {
        return variables.hashCode();
    }

    @Override
    public String toString() {
        return NAME + variables;
    }

    /**
     * Returns a new builder, which leaves every position that may be left out omitted.
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * The builder of {@link WithMixedQuery}: reusable and not thread-safe, and {@code build()} does not reset it.
     */
    public static final class Builder {
        private InputValue<MIxedInput> input = InputValue.omitted();

        private InputValue<MIxedEnum> kind = InputValue.omitted();

        private Builder() {
        }

        /**
         * Sends the value of {@code input}; null sends an explicit null.
         */
        public Builder input(@Nullable MIxedInput input) {
            this.input = InputValue.ofNullable(input);
            return this;
        }

        /**
         * Sets {@code input} to a value, to an explicit null, or back to omitted.
         */
        public Builder inputInput(InputValue<MIxedInput> input) {
            this.input = Objects.requireNonNull(input, "input");
            return this;
        }

        /**
         * Sends the value of {@code input} when it is not null, and changes nothing when it is null.
         */
        public Builder inputIfNotNull(@Nullable MIxedInput input) {
            if (input != null) {
                this.input = InputValue.of(input);
            }
            return this;
        }

        /**
         * Sends the value of {@code kind}; null sends an explicit null.
         */
        public Builder kind(@Nullable MIxedEnum kind) {
            this.kind = InputValue.ofNullable(kind);
            return this;
        }

        /**
         * Sets {@code kind} to a value, to an explicit null, or back to omitted.
         */
        public Builder kindInput(InputValue<MIxedEnum> kind) {
            this.kind = Objects.requireNonNull(kind, "kind");
            return this;
        }

        /**
         * Sends the value of {@code kind} when it is not null, and changes nothing when it is null.
         */
        public Builder kindIfNotNull(@Nullable MIxedEnum kind) {
            if (kind != null) {
                this.kind = InputValue.of(kind);
            }
            return this;
        }

        /**
         * Builds the value.
         *
         * @return the value
         * @throws IllegalStateException when a required position was not set, or was set to null
         */
        public WithMixedQuery build() {
            return new WithMixedQuery(new Variables(input, kind));
        }
    }

    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    public record Data(
            String __typename,
            @Nullable MixedCase mixedCase
    ) {
    }

    /**
     * @param fragments The fragments that the selection spreads, each read from the same object as the selection.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable.Serializable
    @Serdeable.Deserializable(
            using = MixedCase.Reader.class
    )
    public record MixedCase(
            String __typename,
            String title,
            @JsonIgnore MixedCase.Fragments fragments
    ) {
        @Generated("io.micronaut.graphql.tools.codegen")
        @Serdeable.Deserializable
        record Wire(
                String __typename,
                String title
        ) {
        }

        @Singleton
        static final class Reader implements Deserializer<MixedCase> {
            private final JsonMapper mapper;

            Reader(JsonMapper mapper) {
                this.mapper = mapper;
            }

            @Override
            public MixedCase deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super MixedCase> type) throws IOException {
                JsonNode node = decoder.decodeNode();
                Wire wire = mapper.readValueFromTree(node, Argument.of(Wire.class));
                MIxedFragment fragment0 = mapper.readValueFromTree(node, Argument.of(MIxedFragment.class));
                return new MixedCase(wire.__typename(), wire.title(), new Fragments(fragment0));
            }
        }

        /**
         * The fragments that a selection spreads, each a record that is read from the same object as the selection.
         */
        @Generated("io.micronaut.graphql.tools.codegen")
        public record Fragments(
                MIxedFragment mIxedFragment
        ) {
        }
    }

    /**
     * The variables of the operation {@code withMixed}.
     */
    @Generated("io.micronaut.graphql.tools.codegen")
    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    public record Variables(
            @NonNull InputValue<MIxedInput> input,
            @NonNull InputValue<MIxedEnum> kind
    ) {
        public Variables(@NonNull InputValue<MIxedInput> input, @NonNull InputValue<MIxedEnum> kind) {
            this.input = input == null ? InputValue.omitted() : input;
            this.kind = kind == null ? InputValue.omitted() : kind;
        }
    }
}
