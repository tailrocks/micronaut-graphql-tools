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
package io.micronaut.graphql.tools.generated;

import graphql.schema.DataFetchingEnvironment;
import io.micronaut.core.annotation.Experimental;
import io.micronaut.core.annotation.NonNull;

import java.util.List;
import java.util.Map;

/**
 * Generated binding candidates for one schema. The runtime checks the schema fingerprint and still selects and verifies
 * the actual Micronaut bean, method and type mapping before it uses a candidate.
 */
@Experimental
public interface GraphQLGeneratedBindings {

    /**
     * @return the SHA-256 fingerprint of the schema used to generate these bindings
     */
    @NonNull
    String getSchemaSha256();

    /**
     * Registers the generated candidates.
     *
     * @param registrar the runtime registry
     */
    void register(@NonNull Registrar registrar);

    /** Receives candidates emitted from a generated server schema. */
    @Experimental
    interface Registrar {

        /**
         * Registers a resolver method on a root operation type.
         *
         * @param coordinate the GraphQL field coordinate
         * @param contractType the generated resolver contract
         * @param methodName the generated contract method name
         * @param parameterTypes the JVM parameter classes in contract order
         * @param parameterPlan the parameter slots in generated method order
         * @param sourceLocation the schema source location
         * @param call the direct contract call
         * @param <T> the resolver contract type
         */
        <T> void root(@NonNull String coordinate, @NonNull Class<T> contractType, @NonNull String methodName,
                      @NonNull List<Class<?>> parameterTypes, @NonNull List<String> parameterPlan,
                      @NonNull String sourceLocation,
                      @NonNull ResolverCall<T> call);

        /**
         * Registers a resolver method on an object type.
         *
         * @param coordinate the GraphQL field coordinate
         * @param contractType the generated resolver contract
         * @param methodName the generated contract method name
         * @param parameterTypes the JVM parameter classes in contract order
         * @param parameterPlan the parameter slots in generated method order
         * @param sourceLocation the schema source location
         * @param call the direct contract call
         * @param <T> the resolver contract type
         */
        <T> void typeResolver(@NonNull String coordinate, @NonNull Class<T> contractType, @NonNull String methodName,
                              @NonNull List<Class<?>> parameterTypes, @NonNull List<String> parameterPlan,
                              @NonNull String sourceLocation,
                              @NonNull ResolverCall<T> call);

        /**
         * Registers a generated model property accessor.
         *
         * @param coordinate the GraphQL field coordinate
         * @param ownerType the generated model type
         * @param memberName the generated accessor name
         * @param trivial whether the property has no arguments and needs no execution adapter
         * @param sourceLocation the schema source location
         * @param read the direct accessor call
         * @param <T> the model type
         */
        <T> void property(@NonNull String coordinate, @NonNull Class<T> ownerType, @NonNull String memberName,
                          boolean trivial, @NonNull String sourceLocation, @NonNull PropertyReader<T> read);

        /**
         * Registers a generated input constructor.
         *
         * @param typeName the input type name in the schema
         * @param inputType the generated input type
         * @param fieldOrder the constructor fields in generated order
         * @param sourceLocation the schema source location
         * @param construct the direct constructor call
         * @param <T> the input type
         */
        <T> void input(@NonNull String typeName, @NonNull Class<T> inputType, @NonNull List<String> fieldOrder,
                       @NonNull String sourceLocation, @NonNull InputConstructor<T> construct);

        /**
         * Registers the schema names and generated constants of an enum.
         *
         * @param typeName the enum type name in the schema
         * @param enumType the generated enum type
         * @param values the schema value names and their generated constants
         * @param sourceLocation the schema source location
         * @param <E> the enum type
         */
        <E extends Enum<E>> void enumValues(@NonNull String typeName, @NonNull Class<E> enumType,
                                            @NonNull Map<String, E> values, @NonNull String sourceLocation);

        /**
         * Registers the generated members of an abstract schema type.
         *
         * @param typeName the interface or union type name
         * @param kind the schema kind: {@code interface}, {@code union} or {@code object-interface}
         * @param abstractType the generated interface or union type
         * @param members schema object names and generated classes
         * @param sourceLocation the schema source location
         */
        void typeResolver(@NonNull String typeName, @NonNull String kind, @NonNull Class<?> abstractType,
                          @NonNull Map<String, Class<?>> members, @NonNull String sourceLocation);

        /**
         * Registers the Java class assumed for a custom scalar.
         *
         * @param typeName the scalar name
         * @param javaType the generated Java class name
         * @param sourceLocation the schema source location
         */
        void scalar(@NonNull String typeName, @NonNull Class<?> javaType, @NonNull String sourceLocation);
    }

    /**
     * A generated resolver call for a resolver contract.
     *
     * @param <T> the resolver contract type
     */
    @Experimental
    @FunctionalInterface
    interface ResolverCall<T> {

        /**
         * @param resolver the bean selected by the runtime binder
         * @param environment the GraphQL field environment
         * @param arguments the preplanned argument slots
         * @return the resolver result
         * @throws Exception when the resolver throws
         */
        Object invoke(@NonNull T resolver, @NonNull DataFetchingEnvironment environment,
                      @NonNull ArgumentReader arguments) throws Exception;
    }

    /** Reads one parameter slot from a preplanned GraphQL resolver invocation. */
    @Experimental
    @FunctionalInterface
    interface ArgumentReader {

        /**
         * @param environment the GraphQL field environment
         * @param slot the slot in the generated parameter plan
         * @return the converted parameter value
         */
        Object read(@NonNull DataFetchingEnvironment environment, int slot);
    }

    /**
     * Reads one generated model property from an instance of type {@code T}.
     *
     * @param <T> the generated model type
     */
    @Experimental
    @FunctionalInterface
    interface PropertyReader<T> {

        /**
         * @param value the model instance
         * @return the property value
         */
        Object read(@NonNull T value);
    }

    /**
     * Constructs one generated input type of type {@code T} from values in schema field order.
     *
     * @param <T> the generated input type
     */
    @Experimental
    @FunctionalInterface
    interface InputConstructor<T> {

        /**
         * @param values values in the generated constructor order
         * @return the input instance
         */
        T construct(@NonNull Object[] values);
    }
}
