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
package io.micronaut.graphql.tools.visitor;

import io.micronaut.context.ApplicationContext;
import io.micronaut.inject.BeanDefinition;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Reads, from the bean definition of a compiled class, the {@code @Secured} values of its executable method of a name, as
 * the security module reads them. It is loaded by the class loader of the compiled classes (see ContractGuardsSpec) and
 * answers in JDK types.
 */
public final class ContractGuardsReader {

    static final String SECURED = "io.micronaut.security.annotation.Secured";

    private ContractGuardsReader() {
    }

    public static List<String> read(String type, String method) throws ClassNotFoundException {
        return read(type, method, null);
    }

    /**
     * @param type the name of the bean class
     * @param method the name of the executable method
     * @param firstParameter the class name of the first parameter, to tell the overloads of a method apart, or null for any
     * @return the roles of the {@code @Secured} annotation of the method, sorted
     * @throws ClassNotFoundException if the bean class cannot be loaded
     */
    public static List<String> read(String type, String method, String firstParameter) throws ClassNotFoundException {
        try (ApplicationContext context = ApplicationContext.builder(java.util.Map.of("micronaut.graphql.tools.eager-init", false)).start()) {
            BeanDefinition<?> definition = context.getBeanDefinition(Class.forName(type, true,
                    Thread.currentThread().getContextClassLoader()));
            return definition.getExecutableMethods().stream()
                    .filter(it -> it.getMethodName().equals(method))
                    .filter(it -> firstParameter == null || it.getArguments()[0].getType().getName().equals(firstParameter))
                    .findFirst()
                    .map(it -> Arrays.stream(it.getAnnotationMetadata().stringValues(SECURED)).sorted().toList())
                    .orElseThrow(() -> new IllegalStateException("no executable method " + method + " on " + type));
        }
    }

    /**
     * Reads the guards of many beans with one application context.
     *
     * @param types the names of the bean classes
     * @return for each bean class, for each executable method as {@code name(simple parameter types)}, one entry per method of
     * that signature: its {@code @Secured} roles, sorted
     * @throws ClassNotFoundException if a bean class cannot be loaded
     */
    public static Map<String, Map<String, List<List<String>>>> readAll(List<String> types) throws ClassNotFoundException {
        Map<String, Map<String, List<List<String>>>> out = new LinkedHashMap<>();
        try (ApplicationContext context = ApplicationContext.builder(Map.of("micronaut.graphql.tools.eager-init", false)).start()) {
            for (String type : types) {
                Map<String, List<List<String>>> methods = new LinkedHashMap<>();
                out.put(type, methods);
                BeanDefinition<?> definition = context.getBeanDefinition(Class.forName(type, true,
                        Thread.currentThread().getContextClassLoader()));
                definition.getExecutableMethods().forEach(it -> {
                    String key = it.getMethodName() + "(" + Arrays.stream(it.getArguments()).map(a -> a.getType().getSimpleName())
                            .collect(Collectors.joining(",")) + ")";
                    methods.computeIfAbsent(key, k -> new ArrayList<>())
                            .add(Arrays.stream(it.getAnnotationMetadata().stringValues(SECURED)).sorted().toList());
                });
            }
        }
        return out;
    }
}
