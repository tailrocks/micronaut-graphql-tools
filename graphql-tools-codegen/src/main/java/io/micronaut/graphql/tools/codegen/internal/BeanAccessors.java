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

import io.micronaut.graphql.tools.codegen.Language;
import io.micronaut.graphql.tools.codegen.ModelStyle;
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
 * Micronaut ({@code NameUtils}), which the main class path of the generator does not have, so they are repeated here and compared
 * with that tool by a test.
 */
public final class BeanAccessors {

    private BeanAccessors() {
    }

    /**
     * Whether a Java or Groovy interface declares {@code getX()} for its fields, and not {@code x()}. The generated models implement
     * an SDL interface, so it follows {@code modelStyle} (Groovy always has getters, which its properties write); an object type that
     * {@code interfaceTypes} generates as an interface is implemented by hand-written classes, so {@code interfaceAccessors} decides.
     *
     * @param type    the interface
     * @param options the options of the generation
     * @return true for {@code getX()}, false for {@code x()}
     */
    public static boolean getterInterface(AbstractType type, Options options) {
        boolean followed = options.modelStyle() == ModelStyle.BEAN || options.language() == Language.GROOVY;
        if (type.kind() != AbstractType.Kind.OBJECT) {
            return followed;
        }
        return switch (options.interfaceAccessors()) {
            case FOLLOW_MODEL_STYLE -> followed;
            case FLUENT -> false;
            case BEAN -> true;
        };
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

    /**
     * Whether Groovy writes the getter of a property with another name than {@code get} plus {@link #suffix(String)}: it keeps a name
     * whose first letter is lower-case and whose second is upper-case, so {@code aB} gets {@code getaB}, not {@code getAB}.
     *
     * @param name the identifier of the property
     * @return true when the getter that Groovy writes is not the getter of the bean rules
     */
    public static boolean groovyWritesOtherGetter(String name) {
        return name.length() > 1 && Character.isLowerCase(name.charAt(0)) && Character.isUpperCase(name.charAt(1));
    }

    /**
     * Whether a field named {@code name} is declared by one of the interfaces, transitively. The class that implements it must have the
     * getter that the interface declares.
     *
     * @param name            the identifier of the field
     * @param implemented     the interfaces that the type implements
     * @param abstractsByName the interfaces and unions by qualified name
     * @return true when an interface has the field
     */
    public static boolean interfaceDeclares(String name, List<Names> implemented, Map<String, AbstractType> abstractsByName) {
        return interfaceDeclares(name, implemented, abstractsByName, new HashSet<>());
    }

    private static boolean interfaceDeclares(String name, List<Names> implemented, Map<String, AbstractType> abstractsByName,
                                             Set<String> visited) {
        for (Names names : implemented) {
            AbstractType declared = abstractsByName.get(names.qualifiedName());
            if (declared == null || !visited.add(names.qualifiedName())) {
                continue;
            }
            if (declared.fields().stream().anyMatch(candidate -> candidate.name().equals(name) && candidate.arguments().isEmpty())
                    || interfaceDeclares(name, declared.implemented(), abstractsByName, visited)) {
                return true;
            }
        }
        return false;
    }
}
