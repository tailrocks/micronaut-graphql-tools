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
package example.guards;

import example.guards.model.Both;
import example.guards.model.Deep;
import example.guards.model.Direct;
import example.guards.model.Impl;
import example.guards.model.Plain;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.graphql.tools.internal.model.ModelMemberIndex;
import io.micronaut.security.annotation.Secured;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InterfaceGuardsTest {

    @SuppressWarnings("unchecked")
    private static void assertGuards(Class<?> model, String field, String... expected) {
        var properties = new ModelMemberIndex(BeanIntrospection.getIntrospection((Class<Object>) model)).properties(field);

        assertEquals(1, properties.size(), model.getSimpleName() + "." + field);
        List<String> guards = Arrays.asList(properties.get(0).getAnnotationMetadata().stringValues(Secured.class));
        assertEquals(List.of(expected), guards, model.getSimpleName() + "." + field);
    }

    @Test
    void anInterfaceOnlyGuardReachesTheImplementer() {
        assertGuards(Impl.class, "token", "ADMIN");
        assertGuards(Impl.class, "Shout", "ADMIN");
    }

    @Test
    void aDirectGuardIsKept() {
        assertGuards(Direct.class, "token", "ADMIN");
    }

    @Test
    void aPlainFieldCarriesNoGuard() {
        assertGuards(Plain.class, "token");
    }

    @Test
    void theGuardsOfTwoInterfacesReach() {
        assertGuards(Both.class, "token", "ADMIN");
        assertGuards(Both.class, "Shout", "ADMIN");
        assertGuards(Both.class, "owner", "STAFF");
    }

    @Test
    void aGuardTwoLevelsUpReaches() {
        assertGuards(Deep.class, "secret", "ADMIN");
    }
}
