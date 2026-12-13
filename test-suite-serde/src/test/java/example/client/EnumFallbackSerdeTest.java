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
package example.client;

import com.fasterxml.jackson.annotation.JsonEnumDefaultValue;
import io.micronaut.core.type.Argument;
import io.micronaut.json.JsonMapper;
import io.micronaut.serde.Decoder;
import io.micronaut.serde.Deserializer;
import io.micronaut.serde.annotation.Serdeable;
import io.micronaut.serde.exceptions.InvalidPropertyFormatException;
import io.micronaut.test.extensions.junit5.annotation.MicronautTest;
import io.micronaut.test.support.TestPropertyProvider;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@MicronautTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EnumFallbackSerdeTest implements TestPropertyProvider {

    @Inject
    JsonMapper mapper;

    @Override
    public Map<String, String> getProperties() {
        return Map.of("micronaut.server.port", "-1");
    }

    @Test
    void enumDefaultAnnotationAloneDoesNotReadUnknownValues() {
        assertThrows(InvalidPropertyFormatException.class, () -> mapper.readValue("{\"status\":\"FUTURE\"}",
                Argument.of(AnnotationOnlyResponse.class)));
    }

    @Test
    void aDeserializerMapsKnownAndUnknownValues() throws IOException {
        assertEquals(CustomStatus.OPEN, mapper.readValue("{\"status\":\"OPEN\"}", Argument.of(CustomResponse.class)).status());
        assertEquals(CustomStatus.UNKNOWN__, mapper.readValue("{\"status\":\"FUTURE\"}", Argument.of(CustomResponse.class)).status());
    }

    @Serdeable
    record AnnotationOnlyResponse(AnnotationOnlyStatus status) {
    }

    @Serdeable
    enum AnnotationOnlyStatus {
        OPEN,
        @JsonEnumDefaultValue
        UNKNOWN__
    }

    @Serdeable.Serializable
    @Serdeable.Deserializable(using = CustomStatus.Fallback.class)
    enum CustomStatus {
        OPEN,
        @JsonEnumDefaultValue
        UNKNOWN__;

        @Singleton
        static final class Fallback implements Deserializer<CustomStatus> {
            @Override
            public CustomStatus deserialize(Decoder decoder, Deserializer.DecoderContext context, Argument<? super CustomStatus> type)
                    throws IOException {
                String name = decoder.decodeString();
                for (CustomStatus constant : values()) {
                    if (constant.name().equals(name)) {
                        return constant;
                    }
                }
                return UNKNOWN__;
            }
        }
    }

    @Serdeable
    record CustomResponse(CustomStatus status) {
    }
}
