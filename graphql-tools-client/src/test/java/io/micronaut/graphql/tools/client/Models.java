/*
 * Copyright 2021-2026 original authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.micronaut.graphql.tools.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.core.annotation.NonNull;
import io.micronaut.graphql.tools.client.scalar.MillisCodec;
import io.micronaut.serde.annotation.Serdeable;

import java.time.Instant;
import java.util.List;

final class Models {

    private Models() {
    }

    @Serdeable
    record Book(String title, int pages, Long id) {
    }

    @Serdeable
    record BookQuery(Book book) {
    }

    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    record Patch(InputValue<String> title, InputValue<Integer> pages, InputValue<List<String>> tags, InputValue<Patch> nested,
                 InputValue<List<Patch>> children) {
    }

    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    record Readable(@NonNull InputValue<String> title, @NonNull InputValue<Integer> pages, @NonNull InputValue<List<String>> tags,
                    @NonNull InputValue<Readable> nested, @NonNull InputValue<List<Readable>> children) {
    }

    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    record Open(InputValue<Object> value) {
    }

    enum Shelf {
        FICTION, REFERENCE
    }

    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    record Typed(@NonNull InputValue<Shelf> shelf, @NonNull InputValue<List<Shelf>> shelves,
                 @Serdeable.Serializable(using = MillisCodec.class) @Serdeable.Deserializable(using = MillisCodec.class)
                 @NonNull InputValue<Instant> moment,
                 @Serdeable.Serializable(using = MillisCodec.class) @Serdeable.Deserializable(using = MillisCodec.class)
                 @NonNull InputValue<List<Instant>> moments) {
    }

    @Serdeable
    @JsonInclude(JsonInclude.Include.NON_ABSENT)
    record Required(List<String> ids, InputValue<String> note, InputValue<String> cleared) {
    }

    @Serdeable
    record Filter(String name, List<String> tags) {
    }

    @Serdeable
    @JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
    @JsonSubTypes({
            @JsonSubTypes.Type(value = Cat.class, name = "Cat"),
            @JsonSubTypes.Type(value = Dog.class, name = "Dog")
    })
    interface Pet {
    }

    @Serdeable
    record Cat(String name) implements Pet {
    }

    @Serdeable
    record Dog(String name) implements Pet {
    }
}
