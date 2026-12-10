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

import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The names of the accessors and of the properties of a generated bean, shared by lowering and emission. The naming rules belong to
 * Micronaut ({@code NameUtils}) and Groovy ({@code BeanUtils}), which the main class path of the generator does not have, so they are
 * repeated here and compared with those tools by a test.
 */
public final class BeanAccessors {

    private static final String DEPRECATED_DIRECTIVE = "deprecated";

    private BeanAccessors() {
    }

    /**
     * The suffix of a getter or a setter that the generator writes for a name.
     *
     * @param name the identifier of the property
     * @return the name with an upper-case first letter
     */
    public static String suffix(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }

    /**
     * Micronaut's {@code NameUtils.decapitalize}: the first letter is lower-cased, unless the second and the third character, as far
     * as the name has them, are upper-case.
     *
     * @param name a name that is not empty
     * @return the decapitalized name
     */
    public static String decapitalize(String name) {
        if (!Character.isUpperCase(name.charAt(0))) {
            return name;
        }
        boolean acronym = name.length() > 1 && name.substring(1, Math.min(name.length(), 3)).chars().allMatch(Character::isUpperCase);
        return acronym ? name : Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    /**
     * The name of the property that Micronaut's introspection makes of the getter that the generator writes for a name. The runtime
     * hands a constructor argument, and the annotations of the getter, to the property of exactly this name.
     *
     * @param name the identifier of the field
     * @return the name of the property
     */
    public static String propertyOfGetter(String name) {
        return decapitalize(suffix(name));
    }

    /**
     * Groovy's {@code BeanUtils.capitalize}, the suffix of the accessors that Groovy writes for a property: a name such as
     * {@code aB} keeps its first letter.
     *
     * @param name a name that is not empty
     * @return the suffix
     */
    public static String groovySuffix(String name) {
        return name.length() > 1 && Character.isLowerCase(name.charAt(0)) && Character.isUpperCase(name.charAt(1)) ? name : suffix(name);
    }

    /**
     * Whether the Groovy emitter writes the getter of a property itself: it does so to carry an annotation that a directive other
     * than {@code deprecated} maps to.
     *
     * @param directives the directives of the field and those that it inherits
     * @param options    the options
     * @return {@code true} for an explicit getter, {@code false} for the one that Groovy writes
     */
    public static boolean groovyWritesGetter(List<AppliedDirective> directives, Options options) {
        return directives.stream().anyMatch(directive -> !directive.name().equals(DEPRECATED_DIRECTIVE)
                && options.directiveAnnotations().containsKey(directive.name()));
    }

    /**
     * The directives of the fields named {@code name} in the interfaces, transitively.
     *
     * @param name            the identifier of the field
     * @param implemented     the interfaces that the type implements
     * @param abstractsByName the interfaces and unions by qualified name
     * @return the directives
     */
    public static List<AppliedDirective> interfaceDirectives(String name, List<Names> implemented,
                                                             Map<String, AbstractType> abstractsByName) {
        return interfaceDirectives(name, implemented, abstractsByName, new HashSet<>());
    }

    private static List<AppliedDirective> interfaceDirectives(String name, List<Names> implemented,
                                                              Map<String, AbstractType> abstractsByName, Set<String> visited) {
        List<AppliedDirective> directives = new ArrayList<>();
        for (Names names : implemented) {
            AbstractType declared = abstractsByName.get(names.qualifiedName());
            if (declared == null || !visited.add(names.qualifiedName())) {
                continue;
            }
            for (Field candidate : declared.fields()) {
                if (candidate.name().equals(name)) {
                    directives.addAll(candidate.directives());
                }
            }
            directives.addAll(interfaceDirectives(name, declared.implemented(), abstractsByName, visited));
        }
        return directives;
    }
}
