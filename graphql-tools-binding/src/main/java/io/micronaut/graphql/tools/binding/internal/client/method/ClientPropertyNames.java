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
package io.micronaut.graphql.tools.binding.internal.client.method;

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.binding.internal.model.AnnotationView;
import io.micronaut.graphql.tools.binding.internal.model.JProperty;

/** The serialized property names used when checking client inputs and results. */
@Internal
final class ClientPropertyNames {

    private static final String SERDE_CONFIG = "io.micronaut.serde.config.annotation.SerdeConfig";
    private static final String JSON_PROPERTY = "com.fasterxml.jackson.annotation.JsonProperty";

    private ClientPropertyNames() {
    }

    /**
     * @param property a readable input property or writable result property
     * @param annotations the property's compile-time annotation view
     * @return the effective serialized name, with Micronaut Serialization's resolved property name taking precedence
     */
    static String serialized(JProperty property, AnnotationView annotations) {
        return annotations.stringValue(SERDE_CONFIG, "property").filter(it -> !it.isEmpty())
                .or(() -> annotations.stringValue(JSON_PROPERTY, "value").filter(it -> !it.isEmpty()))
                .orElse(property.name());
    }
}
