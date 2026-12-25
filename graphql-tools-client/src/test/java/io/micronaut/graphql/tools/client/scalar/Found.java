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
package io.micronaut.graphql.tools.client.scalar;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import io.micronaut.serde.annotation.Serdeable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * A union whose members hold scalars that a codec reads. Its object is buffered when {@code __typename} is not the first field.
 */
@Serdeable
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, property = "__typename")
@JsonSubTypes(@JsonSubTypes.Type(value = Found.Order.class, name = "Order"))
public interface Found {

    /**
     * The member.
     *
     * @param count   a long that is read as text
     * @param counts  a list of them
     * @param amount  a decimal that is read as text
     * @param created an instant that is read with a number method
     */
    @Serdeable
    record Order(@Serdeable.Deserializable(using = CountCodec.class) @Serdeable.Serializable(using = CountCodec.class) Long count,
                 @Serdeable.Deserializable(using = CountCodec.class) @Serdeable.Serializable(using = CountCodec.class) List<Long> counts,
                 @Serdeable.Deserializable(using = AmountCodec.class) @Serdeable.Serializable(using = AmountCodec.class) BigDecimal amount,
                 @Serdeable.Deserializable(using = MillisCodec.class) @Serdeable.Serializable(using = MillisCodec.class) Instant created)
            implements Found {
    }
}
