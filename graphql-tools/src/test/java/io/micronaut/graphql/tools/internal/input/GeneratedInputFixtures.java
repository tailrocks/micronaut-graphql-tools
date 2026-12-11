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
package io.micronaut.graphql.tools.internal.input;

import io.micronaut.core.annotation.Creator;
import io.micronaut.core.annotation.Introspected;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.annotation.GraphQLField;

/**
 * The input classes that the generator writes with {@code inputStyle} BEAN for {@code input Odd { Title aB xAxis }} and
 * {@code input Plain { xAxis }}: final, read-only, with an all-args {@code @Creator} constructor in schema order. The creator
 * parameter of {@code Title} is {@code title}, and the one of {@code aB} is {@code AB}.
 */
public final class GeneratedInputFixtures {

    private GeneratedInputFixtures() {
    }

    /** The input with the two fields whose creator parameter differs from the field name, and a plain camelCase field. */
    @Introspected
    public static final class Odd {

        private final String title;
        private final String AB;
        private final String xAxis;

        @Creator
        public Odd(@Nullable String title, @Nullable String AB, @Nullable String xAxis) {
            this.title = title;
            this.AB = AB;
            this.xAxis = xAxis;
        }

        @GraphQLField("Title")
        @Nullable
        public String getTitle() {
            return title;
        }

        @GraphQLField("aB")
        @Nullable
        public String getAB() {
            return AB;
        }

        @Nullable
        public String getXAxis() {
            return xAxis;
        }
    }

    /** The input with one plain camelCase field, whose generated constructor the runtime selects in every case. */
    @Introspected
    public static final class Plain {

        private final String xAxis;

        @Creator
        public Plain(@Nullable String xAxis) {
            this.xAxis = xAxis;
        }

        @Nullable
        public String getXAxis() {
            return xAxis;
        }
    }
}
