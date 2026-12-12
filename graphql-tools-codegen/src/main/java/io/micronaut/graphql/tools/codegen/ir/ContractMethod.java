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
package io.micronaut.graphql.tools.codegen.ir;

import io.micronaut.graphql.tools.codegen.Origin;
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.Coordinate;
import io.micronaut.graphql.tools.codegen.ir.shared.Docs;
import io.micronaut.graphql.tools.codegen.ir.shared.ResultShape;
import io.micronaut.graphql.tools.codegen.ir.shared.TypeRef;
import io.micronaut.graphql.tools.codegen.ir.shared.Wrapper;

import java.util.List;
import java.util.Objects;

/**
 * A method of a resolver contract: one root field.
 *
 * @param name       the method name; the field name until a renaming rule exists
 * @param coordinate the field that the method resolves
 * @param returns    the type of the field
 * @param arguments  the arguments of the field in schema order
 * @param wrapper    the return shape
 * @param result     whether the value, or each element of a list, is a {@code DataFetcherResult}
 * @param optional   whether the return type is an {@code Optional} of the nullable type of the field
 * @param environment whether the method takes the {@code DataFetchingEnvironment} as its last parameter
 * @param throwsException whether the method declares {@code throws Exception}
 * @param docs       the description and the deprecation of the field
 * @param directives the applied directives of the field
 * @param origin     where the field is defined
 * @param dataLoaders the {@code DataLoader} parameters, after the arguments and before the environment; empty for none
 */
public record ContractMethod(String name, Coordinate coordinate, TypeRef returns, List<Argument> arguments, Wrapper wrapper,
                             ResultShape result, boolean optional, boolean environment, boolean throwsException, Docs docs, List<AppliedDirective> directives, Origin origin,
                             List<DataLoaderParameter> dataLoaders) {

    /**
     * Creates a method without {@code DataLoader} parameters.
     *
     * @deprecated use the constructor that takes {@code dataLoaders}
     */
    @Deprecated
    public ContractMethod(String name, Coordinate coordinate, TypeRef returns, List<Argument> arguments, Wrapper wrapper,
                          ResultShape result, boolean optional, boolean environment, boolean throwsException, Docs docs,
                          List<AppliedDirective> directives, Origin origin) {
        this(name, coordinate, returns, arguments, wrapper, result, optional, environment, throwsException, docs, directives, origin, List.of());
    }

    /**
     * Creates a method, keeping immutable copies of the lists.
     */
    public ContractMethod {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(coordinate, "coordinate");
        Objects.requireNonNull(returns, "returns");
        Objects.requireNonNull(wrapper, "wrapper");
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(docs, "docs");
        Objects.requireNonNull(origin, "origin");
        arguments = List.copyOf(arguments);
        directives = List.copyOf(directives);
        dataLoaders = List.copyOf(dataLoaders);
    }

    /**
     * A {@code DataLoader<Key, Value>} parameter of a contract method, from the option {@code dataLoaderParameters}.
     *
     * @param name  the name of the loader, which is the name of the parameter
     * @param key   the key type
     * @param value the value type
     */
    public record DataLoaderParameter(String name, TypeRef key, TypeRef value) {

        /**
         * Creates the parameter.
         */
        public DataLoaderParameter {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
        }
    }
}
