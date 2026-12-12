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
package io.micronaut.graphql.tools.codegen.internal;

import io.micronaut.graphql.tools.codegen.ir.Argument;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod.DataLoaderParameter;

import java.util.HashSet;
import java.util.Set;

/**
 * The names of the parameters that the generator injects into a contract method, shared by the emitters. The arguments of the field and
 * the {@code DataLoader} parameters keep the names that the schema and the option give them; the source and the environment move to a
 * name with a leading underscore when one of those names is taken, so no two parameters of a method share a name.
 *
 * @param source      the name of the source parameter, or {@code null} for a method without one
 * @param environment the name of the {@code DataFetchingEnvironment} parameter, or {@code null} for a method without one
 */
public record InjectedParameterNames(String source, String environment) {

    /**
     * Allocates the names of one method.
     *
     * @param method    the method
     * @param hasSource whether the method takes the source object as its first parameter
     * @return the names
     */
    public static InjectedParameterNames of(ContractMethod method, boolean hasSource) {
        Set<String> taken = new HashSet<>();
        method.arguments().stream().map(Argument::name).forEach(taken::add);
        method.dataLoaders().stream().map(DataLoaderParameter::name).forEach(taken::add);
        String source = hasSource ? free("source", taken) : null;
        String environment = method.environment() ? free("environment", taken) : null;
        return new InjectedParameterNames(source, environment);
    }

    private static String free(String base, Set<String> taken) {
        String name = base;
        while (!taken.add(name)) {
            name = "_" + name;
        }
        return name;
    }
}
