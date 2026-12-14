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
package io.micronaut.graphql.tools.benchmarks.loopback;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoopbackCasesTest {

    @Test
    void responseBodyKeepsItsByteSizeUnderArabicFormattingLocale() {
        Locale previous = Locale.getDefault(Locale.Category.FORMAT);
        try {
            Locale.setDefault(Locale.Category.FORMAT, Locale.forLanguageTag("ar-EG"));

            String body = LoopbackServer.body();

            assertEquals(LoopbackServer.BODY_BYTES, body.getBytes(StandardCharsets.UTF_8).length);
            assertTrue(body.contains("\"tag-009\""), "tag numbers should use ASCII digits");
        } finally {
            Locale.setDefault(Locale.Category.FORMAT, previous);
        }
    }

    @Test
    void clientVariantsReachTheServerOnItsEphemeralPort() throws Exception {
        try (LoopbackCases cases = new LoopbackCases()) {
            for (String name : List.of(
                    LoopbackCases.CLIENT_DECLARATIVE_LOOPBACK,
                    LoopbackCases.CLIENT_LOW_LEVEL_LOOPBACK,
                    LoopbackCases.CLIENT_RAW_LOOPBACK)) {
                assertNotNull(cases.op(name).run(), name);
            }
        }
    }
}
