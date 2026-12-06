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

import java.util.Arrays;
import java.util.List;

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
}
