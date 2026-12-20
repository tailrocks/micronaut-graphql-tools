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
package io.micronaut.graphql.tools.architecture;

import io.micronaut.core.annotation.Generated;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Classes whose binary names end in {@code $Introspection}, like the ones Micronaut generates for an introspected bean, for the spec that
 * proves what the reflection rule lets such a class do.
 */
final class IntrospectionFixtures {

    private IntrospectionFixtures() {
    }

    /** Generated, and only its method lookup names java.lang.reflect.Method, as a return type. */
    static final class GeneratedBean {

        @Generated(service = "fixture")
        static final class Introspection {

            Method getTargetMethodByIndex(int index) {
                return null;
            }
        }
    }

    /** Generated and named like an introspection, but it also reads a field reflectively. */
    static final class ReflectingGenerated {

        @Generated(service = "fixture")
        static final class Introspection {

            Method getTargetMethodByIndex(int index) {
                return null;
            }

            Object read(Object bean) throws ReflectiveOperationException {
                Field field = bean.getClass().getDeclaredField("x");
                field.setAccessible(true);
                return field.get(bean);
            }
        }
    }

    /** Named and shaped like an introspection, but not annotated as generated: the exemption does not apply. */
    static final class Unmarked {

        static final class Introspection {

            Method getTargetMethodByIndex(int index) {
                return null;
            }
        }
    }
}
