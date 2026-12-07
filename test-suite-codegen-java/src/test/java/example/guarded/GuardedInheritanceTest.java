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
package example.guarded;

import example.guarded.model.Both;
import example.guarded.model.Direct;
import example.guarded.model.Impl;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.security.annotation.Secured;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

// A mapped directive annotation of an interface field reaches the property of every implementing record model, as in the Kotlin and Groovy suites.
class GuardedInheritanceTest {

    private static List<String> roles(Class<?> type, String property) {
        return Arrays.asList(BeanIntrospection.getIntrospection(type).getProperty(property).orElseThrow()
            .getAnnotationMetadata().stringValues(Secured.class));
    }

    @Test
    void aDirectlyGuardedFieldIsSecured() {
        assertEquals(List.of("ADMIN"), roles(Direct.class, "token"));
    }

    @Test
    void anUnguardedFieldIsNotSecured() {
        assertEquals(List.of(), roles(Direct.class, "plain"));
        assertEquals(List.of(), roles(Impl.class, "plain"));
    }

    @Test
    void anInterfaceGuardReachesTheImplementingProperty() {
        assertEquals(List.of("ADMIN"), roles(Impl.class, "token"));
    }

    @Test
    void aGuardOnBothTheInterfaceAndTheTypeIsNotDuplicatedAndTheOtherInterfaceStillApplies() {
        assertEquals(List.of("ADMIN"), roles(Both.class, "token"));
        assertEquals(List.of("AUDITOR"), roles(Both.class, "note"));
    }
}
