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

import io.micronaut.graphql.tools.codegen.ir.Ir;
import io.micronaut.graphql.tools.codegen.ir.ScalarType;

import java.util.List;
import java.util.TreeSet;

/**
 * The packages that the stamp {@code META-INF/micronaut-graphql-tools/codegen.properties} lists: the packages of the generated types that
 * a mapper of Micronaut Serialization has to know to read and write them, that is the models, the inputs, the enums and the abstract
 * types, and in mode {@code CLIENT} also the scalar codecs and the records of the variables of an operation. The packages that hold
 * only other output, such as the resolver contracts, the name constants, the request classes and the client interface, are not listed:
 * a client mapper has no use for them.
 */
final class StampedPackages {

    private StampedPackages() {
    }

    /**
     * The packages of the generated types that a mapper needs.
     *
     * @param ir      the intermediate representation that the emitter wrote the sources from
     * @param options the options of the run
     * @return the packages, sorted and without repeats
     */
    static List<String> of(Ir ir, Options options) {
        TreeSet<String> packages = new TreeSet<>();
        ir.enums().forEach(type -> packages.add(type.names().packageName()));
        ir.inputs().forEach(type -> packages.add(type.names().packageName()));
        ir.models().forEach(type -> packages.add(type.names().packageName()));
        ir.abstractTypes().forEach(type -> packages.add(type.names().packageName()));
        if (options.mode() == Mode.CLIENT) {
            ir.scalars().stream().filter(ScalarType::hasCodec).forEach(scalar -> packages.add(scalar.names().packageName()));
            ir.operations().forEach(operation -> packages.add(operation.variablesType().packageName()));
        }
        packages.remove("");
        return List.copyOf(packages);
    }
}
