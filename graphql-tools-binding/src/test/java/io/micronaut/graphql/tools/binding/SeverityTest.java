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
package io.micronaut.graphql.tools.binding;

import io.micronaut.graphql.tools.binding.internal.finding.DefaultSeverities;
import io.micronaut.graphql.tools.binding.internal.finding.Severity;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SeverityTest {

    @Test
    void theSeveritiesAreFailWarnAndIgnoreReadCaseInsensitively() {
        assertEquals(List.of("fail", "warn", "ignore"),
                Arrays.stream(Severity.values()).map(Severity::token).toList());
        assertEquals(Severity.WARN, Severity.fromToken(" WARN "));
        assertNull(Severity.fromToken("maybe"));
        assertNull(Severity.fromToken(null));
    }

    @Test
    void everyCheckCodeIsInTheDefaultTableAtFailAndNoFailureCodeIs() {
        assertEquals(10, DefaultSeverities.TABLE.size());
        for (BindingCode code : BindingCode.values()) {
            if (code.isCheck()) {
                assertEquals(Severity.FAIL, DefaultSeverities.TABLE.get(code), code.getCode());
            } else {
                assertFalse(DefaultSeverities.TABLE.containsKey(code), code.getCode());
            }
        }
    }

    @Test
    void strictFalseIsWarnForEveryCheck() {
        for (BindingCode code : BindingCode.values()) {
            if (code.isCheck()) {
                assertEquals(Severity.WARN, DefaultSeverities.of(code, false), code.getCode());
            }
        }
    }

    @Test
    void aFailureCodeHasNoDefaultSeverity() {
        assertThrows(IllegalArgumentException.class,
                () -> DefaultSeverities.of(BindingCode.FIELD_NOT_BOUND, true));
    }
}
