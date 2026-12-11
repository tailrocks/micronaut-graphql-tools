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
package io.micronaut.graphql.tools.codegen;

import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;

/**
 * The rule that names a generated type by its schema name: an object type that {@code interfaceTypes} selects is an open interface,
 * and when a type-name prefix or suffix changes its generated name, the interface carries {@code @GraphQLType(name)} with the schema
 * name. Shared by the Java and Kotlin emitters; the Groovy emitter writes Java.
 */
final class OpenInterfaceNames {

    private OpenInterfaceNames() {
    }

    /**
     * @param kind  the kind of the type that the emitter writes
     * @param names the generated name and the schema name of the type
     * @return whether the emitted type carries {@code @GraphQLType(name)} with the schema name
     */
    static boolean needsSchemaName(AbstractType.Kind kind, Names names) {
        return kind == AbstractType.Kind.OBJECT && !names.sdlName().equals(names.simpleName());
    }
}
