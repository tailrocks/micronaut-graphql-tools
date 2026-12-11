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

import example.guarded.model.GuardedInput;
import io.micronaut.core.beans.BeanIntrospection;
import io.micronaut.core.type.Argument;
import io.micronaut.security.annotation.Secured;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

// With inputStyle BEAN a mapped directive annotation of an input field is on the getter, so it is still visible on the introspected property,
// and the introspection still takes the all-args constructor.
class GuardedInputBeanTest {

    private static List<String> roles(String property) {
        return Arrays.asList(BeanIntrospection.getIntrospection(GuardedInput.class).getProperty(property).orElseThrow()
            .getAnnotationMetadata().stringValues(Secured.class));
    }

    @Test
    void aGuardedInputFieldIsStillDetectedOnItsProperty() {
        assertEquals(List.of("ADMIN"), roles("secret"));
    }

    @Test
    void anUnguardedInputFieldIsNotSecured() {
        assertEquals(List.of(), roles("plain"));
    }

    @Test
    void theInputIsABeanThatIntrospectionBuildsThroughItsAllArgsConstructor() {
        BeanIntrospection<GuardedInput> introspection = BeanIntrospection.getIntrospection(GuardedInput.class);

        assertFalse(GuardedInput.class.isRecord());
        assertEquals(List.of("secret", "plain"), Arrays.stream(introspection.getConstructorArguments()).map(Argument::getName).toList());
        assertEquals(new GuardedInput("s", "p"), introspection.instantiate("s", "p"));
    }
}
