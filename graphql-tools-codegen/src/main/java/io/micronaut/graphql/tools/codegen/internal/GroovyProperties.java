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
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;

import java.util.ArrayList;
import java.util.List;

/**
 * The rule that gives a field of a generated Groovy model the name of its property, shared by the emitter and by the name checks
 * so that the checks ask the emitter instead of repeating it. A field whose directives map to annotations other than
 * {@code @deprecated} is a guarded field: the annotations go on an explicit getter, and the field is written under the name of the
 * property of that getter, with {@code @GraphQLField} for the schema name.
 */
public final class GroovyProperties {

    public static final String DEPRECATED_DIRECTIVE = "deprecated";

    private GroovyProperties() {
    }

    /**
     * The name of the Groovy property that a model field becomes.
     *
     * @param name       the identifier of the field
     * @param directives the applied directives of the field
     * @param inherited  the directives of the same-named fields of the interfaces that the type implements
     * @param options    the options of the generation
     * @param bindByName whether the field is a model field, which binds by name; an input field keeps its identifier
     * @return the property name
     */
    public static String propertyName(String name, List<AppliedDirective> directives, List<AppliedDirective> inherited,
                                      Options options, boolean bindByName) {
        return bindByName && guarded(directives, inherited, options) ? BeanAccessors.propertyOfGetter(name) : name;
    }

    /**
     * Whether a directive of the field maps to an annotation for its getter. It reads the mapping, not the annotation, so a template
     * that cannot be resolved, which another check reports, does not stop the name checks.
     *
     * @param directives the applied directives of the field
     * @param inherited  the directives of the same-named fields of the interfaces that the type implements
     * @param options    the options of the generation
     * @return whether the field is guarded
     */
    public static boolean guarded(List<AppliedDirective> directives, List<AppliedDirective> inherited, Options options) {
        return mapped(directives, inherited).stream().anyMatch(directive -> !directive.name().equals(DEPRECATED_DIRECTIVE)
                && options.directiveAnnotations().containsKey(directive.name()));
    }

    /**
     * The directives of the field followed by the inherited ones other than {@code @deprecated}.
     *
     * @param directives the applied directives of the field
     * @param inherited  the directives of the same-named fields of the interfaces that the type implements
     * @return the directives to map
     */
    public static List<AppliedDirective> mapped(List<AppliedDirective> directives, List<AppliedDirective> inherited) {
        List<AppliedDirective> mapped = new ArrayList<>(directives);
        inherited.stream().filter(directive -> !directive.name().equals(DEPRECATED_DIRECTIVE)).forEach(mapped::add);
        return mapped;
    }
}
