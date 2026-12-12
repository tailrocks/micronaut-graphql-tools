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

import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.schema.MergedSchema.MergedType;
import io.micronaut.graphql.tools.codegen.schema.MergedSchema.MergedType.Kind;

import java.util.List;

/**
 * The checks of the {@code openInterfaceTypes} option: an entry must name an interface type of the schema.
 */
final class OpenInterfaceTypes {

    private OpenInterfaceTypes() {
    }

    static void check(Options options, MergedSchema schema, List<Diagnostic> diagnostics) {
        for (int i = 0; i < options.openInterfaceTypes().size(); i++) {
            String name = options.openInterfaceTypes().get(i);
            MergedType type = schema.types.get(name);
            if (type == null || type.kind != Kind.INTERFACE) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_INTERFACE_TYPE,
                        "The option openInterfaceTypes." + i + " names '" + name + "', which is not an interface type of the schema.",
                        "openInterfaceTypes." + i, null));
            }
        }
    }
}
