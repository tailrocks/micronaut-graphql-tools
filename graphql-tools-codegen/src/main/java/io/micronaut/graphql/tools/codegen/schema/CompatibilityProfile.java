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
package io.micronaut.graphql.tools.codegen.schema;

import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.ScalarCompatibility;
import io.micronaut.graphql.tools.codegen.ScalarWireForm;

import java.util.Map;

/**
 * What {@link ScalarCompatibility#GRAPHQL_JAVA_DATETIME} adds to the presets of a client: the class of the scalar {@code Date}, and the
 * wire form of the date and time classes that writes the text of graphql-java-datetime. Without the profile nothing of it applies, so
 * the presets are the ones of {@link ScalarPresets} and {@link ScalarWireForm#presetOf(String)}.
 */
final class CompatibilityProfile {

    private static final String DATE = "Date";
    private static final String DATE_CLASS = "java.util.Date";

    // the classes whose text under the profile is not what Micronaut Serialization or the preset gives: a LocalDateTime and a Date are an
    // instant in UTC, and the others are written as ISO text whatever the serialization settings of the application are
    private static final Map<String, ScalarWireForm> FORMS = Map.of(
            "java.time.LocalDateTime", ScalarWireForm.UTC_INSTANT,
            DATE_CLASS, ScalarWireForm.UTC_INSTANT,
            "java.time.LocalDate", ScalarWireForm.STRING,
            "java.time.LocalTime", ScalarWireForm.STRING,
            "java.time.OffsetDateTime", ScalarWireForm.STRING,
            "java.time.Duration", ScalarWireForm.STRING);

    private CompatibilityProfile() {
    }

    /**
     * The class of a scalar that no mapping names: the preset, and under the profile {@code java.util.Date} for {@code Date}.
     *
     * @param options the options
     * @param name    the SDL name of the scalar
     * @return the qualified class name, or {@code null} when the scalar has no preset
     */
    static String scalarClass(Options options, String name) {
        String preset = ScalarPresets.presets().get(name);
        return preset == null && options.scalarCompatibility() == ScalarCompatibility.GRAPHQL_JAVA_DATETIME && DATE.equals(name) ? DATE_CLASS : preset;
    }

    /**
     * The wire form of a class when {@code scalarWireForms} names none: the form of the profile, else the preset of the class.
     *
     * @param options   the options
     * @param className the qualified name of the class
     * @return the form, or {@code null} when the class has none
     */
    static ScalarWireForm wireForm(Options options, String className) {
        ScalarWireForm form = options.scalarCompatibility() == ScalarCompatibility.GRAPHQL_JAVA_DATETIME ? FORMS.get(className) : null;
        return form != null ? form : ScalarWireForm.presetOf(className);
    }
}
