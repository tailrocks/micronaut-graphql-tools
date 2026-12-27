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
package io.micronaut.graphql.tools.binding.internal.rules;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.util.List;

/**
 * The names of the fields a member can bind. The startup and the compile-time checks name a member's fields with it.
 */
@Internal
public final class FieldNames {

    private FieldNames() {
    }

    /**
     * @param memberName the name of a property or a method of a type class
     * @param declared   the value of {@code @GraphQLField}, or {@code null}
     * @return the name of the field the member binds: the declared name, else the name of the member
     */
    public static String ofMember(String memberName, @Nullable String declared) {
        return declared == null || declared.isEmpty() ? memberName : declared;
    }

    /**
     * @param methodName       the name of a resolver method
     * @param accessorPrefixes whether {@code getX} and {@code isX} also name the field {@code x}
     * @return the names of the fields a method without a declared coordinate can bind: its own, then the unprefixed one
     */
    public static List<String> ofResolverMethod(String methodName, boolean accessorPrefixes) {
        if (accessorPrefixes) {
            String unprefixed = unprefixed(methodName);
            if (unprefixed != null) {
                return List.of(methodName, unprefixed);
            }
        }
        return List.of(methodName);
    }

    /**
     * @param methodName       a method name
     * @param parameterCount   the number of parameters
     * @param returnsVoid      whether the method returns nothing
     * @param returnsBoolean   whether the method returns {@code boolean} or {@code Boolean}
     * @return the property a getter ({@code getX} with a result, {@code isX} with a boolean result, no parameter) or a
     * setter ({@code setX}, one parameter) reads or writes, or {@code null} for any other method
     */
    @Nullable
    public static String accessedProperty(String methodName, int parameterCount, boolean returnsVoid,
                                          boolean returnsBoolean) {
        if (parameterCount == 0) {
            boolean isGetter = !methodName.startsWith("get") && methodName.startsWith("is");
            if (returnsVoid || isGetter && !returnsBoolean) {
                return null;
            }
            return unprefixed(methodName);
        }
        if (parameterCount == 1 && methodName.startsWith("set")) {
            return propertyName(methodName.substring(3));
        }
        return null;
    }

    /**
     * Whether the properties of a class can have accessors with the names that Kotlin gives them. Only a Kotlin class can: in a
     * Java or Groovy class a method of such a name is a member of its own. The accessor of a record
     * component, also of a Kotlin {@code @JvmRecord} class, and an accessor read without a prefix have the name of the property
     * itself, and a property read from its field has no accessor: a {@code getName} method beside such a property is a member
     * of its own.
     *
     * @param kotlin       whether the class is known to be Kotlin
     * @param record       whether the class is a record
     * @param readPrefixes the read prefixes of its {@code @AccessorsStyle}
     * @param accessKinds  the access kinds of its {@code @Introspected}
     * @return whether a method of the class can be the Kotlin accessor of a property
     */
    public static boolean mayHaveKotlinAccessors(boolean kotlin, boolean record, List<String> readPrefixes,
                                                 List<String> accessKinds) {
        return kotlin && !record && !readPrefixes.contains("") && !accessKinds.contains("FIELD");
    }

    /**
     * Whether Kotlin gives a property of this name such an accessor. KSP names a property as Kotlin does, where the JavaBeans rule
     * of {@link #accessedProperty} reads another name from the accessor, as from {@code getIOSVersion} of {@code iOSVersion}.
     *
     * @param methodName     a method name
     * @param parameterCount the number of parameters
     * @param property       the name of a property, not empty
     * @return whether the method is the Kotlin getter or setter of the property
     */
    public static boolean isKotlinAccessor(String methodName, int parameterCount, String property) {
        // Kotlin keeps a name such as isOpen for the getter, and drops its is for the setter
        boolean isName = property.length() > 2 && property.startsWith("is") && !Character.isLowerCase(property.charAt(2));
        String suffix = Character.toUpperCase(property.charAt(0)) + property.substring(1);
        if (parameterCount == 0) {
            return methodName.equals(isName ? property : "get" + suffix);
        }
        return parameterCount == 1 && methodName.equals("set" + (isName ? property.substring(2) : suffix));
    }

    /**
     * @param methodName a method name
     * @return the name without a {@code get} or {@code is} prefix, in the form of a bean property name, or {@code null}
     * when the name has no such prefix followed by an upper-case letter
     */
    @Nullable
    public static String unprefixed(String methodName) {
        int prefix = methodName.startsWith("get") ? 3 : methodName.startsWith("is") ? 2 : 0;
        if (prefix == 0 || methodName.length() == prefix || !Character.isUpperCase(methodName.charAt(prefix))) {
            return null;
        }
        return propertyName(methodName.substring(prefix));
    }

    @Nullable
    private static String propertyName(String rest) {
        if (rest.isEmpty() || !Character.isUpperCase(rest.charAt(0))) {
            return null;
        }
        if (rest.length() > 1 && Character.isUpperCase(rest.charAt(1))) {
            return rest;
        }
        return Character.toLowerCase(rest.charAt(0)) + rest.substring(1);
    }
}
