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
package io.micronaut.graphql.tools.codegen.schema;

import io.micronaut.graphql.tools.codegen.AnnotationTemplate;
import io.micronaut.graphql.tools.codegen.Diagnostic;
import io.micronaut.graphql.tools.codegen.Language;
import io.micronaut.graphql.tools.codegen.Options;
import io.micronaut.graphql.tools.codegen.Origin;
import io.micronaut.graphql.tools.codegen.ir.AbstractType;
import io.micronaut.graphql.tools.codegen.ir.Argument;
import io.micronaut.graphql.tools.codegen.ir.ContractMethod;
import io.micronaut.graphql.tools.codegen.ir.EnumType;
import io.micronaut.graphql.tools.codegen.ir.EnumValue;
import io.micronaut.graphql.tools.codegen.ir.Field;
import io.micronaut.graphql.tools.codegen.ir.InputField;
import io.micronaut.graphql.tools.codegen.ir.InputType;
import io.micronaut.graphql.tools.codegen.ir.ModelType;
import io.micronaut.graphql.tools.codegen.ir.ResolverContract;
import io.micronaut.graphql.tools.codegen.ir.shared.AppliedDirective;
import io.micronaut.graphql.tools.codegen.ir.shared.Names;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Checks the placeholders of {@code directiveAnnotations} against the directives that the schema applies to the elements that get an
 * annotation, and warns about an entry whose directive reaches none of them.
 */
final class DirectiveAnnotationCheck {

    private static final String DEPRECATED = "deprecated";
    private static final Set<String> GUARD_ANNOTATIONS = Set.of(
            "io.micronaut.security.annotation.Secured",
            "jakarta.annotation.security.RolesAllowed", "jakarta.annotation.security.PermitAll", "jakarta.annotation.security.DenyAll",
            "javax.annotation.security.RolesAllowed", "javax.annotation.security.PermitAll", "javax.annotation.security.DenyAll");
    private final Options options;
    private final Predicate<String> nonRepeatable;
    private final List<Diagnostic> diagnostics;
    private final Set<String> used = new HashSet<>();
    private final Set<String> reported = new HashSet<>();

    private DirectiveAnnotationCheck(Options options, Predicate<String> nonRepeatable, List<Diagnostic> diagnostics) {
        this.options = options;
        this.nonRepeatable = nonRepeatable;
        this.diagnostics = diagnostics;
    }

    static void check(Options options, List<EnumType> enums, List<InputType> inputs, List<ModelType> models,
                      List<AbstractType> abstractTypes, List<ResolverContract> contracts, Predicate<String> nonRepeatable,
                      List<Diagnostic> diagnostics) {
        if (options.directiveAnnotations().isEmpty()) {
            return;
        }
        DirectiveAnnotationCheck check = new DirectiveAnnotationCheck(options, nonRepeatable, diagnostics);
        boolean checkDeprecated = options.directiveAnnotations().containsKey(DEPRECATED);
        for (EnumType type : enums) {
            check.site(type.directives(), "the enum " + type.names().sdlName(), type.origin());
            if (checkDeprecated) {
                for (EnumValue value : type.values()) {
                    check.deprecated(value.directives(), "the enum value " + type.names().sdlName() + "." + value.sdlName(), value.origin());
                }
            }
        }
        for (InputType type : inputs) {
            check.site(type.directives(), "the input type " + type.names().sdlName(), type.origin());
            for (InputField field : type.fields()) {
                check.site(field.directives(), "the field " + type.names().sdlName() + "." + field.sdlName(), field.origin());
                check.inputGuards(type.names().sdlName(), field);
            }
        }
        for (ModelType type : models) {
            check.site(type.directives(), "the type " + type.names().sdlName(), type.origin());
            check.typeGuards(type.names().sdlName(), type.directives(), type.origin());
            check.fields(type.names().sdlName(), type.fields());
        }
        if (options.language() == Language.GROOVY) {
            check.groovyConflicts(models, abstractTypes);
        }
        for (AbstractType type : abstractTypes) {
            check.site(type.directives(), "the type " + type.names().sdlName(), type.origin());
            if (type.kind() == AbstractType.Kind.OBJECT) {
                check.typeGuards(type.names().sdlName(), type.directives(), type.origin());
            }
            check.fields(type.names().sdlName(), type.fields());
        }
        for (ResolverContract contract : contracts) {
            for (ContractMethod method : contract.methods()) {
                check.site(method.directives(), "the field " + method.coordinate(), method.origin());
                if (checkDeprecated) {
                    for (Argument argument : method.arguments()) {
                        check.deprecated(argument.directives(),
                                "the argument " + method.coordinate() + "(" + argument.sdlName() + ")", argument.origin());
                    }
                }
            }
        }
        for (String directive : options.directiveAnnotations().keySet()) {
            if (!check.used.contains(directive)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNUSED_DIRECTIVE_ANNOTATION,
                        "The option directiveAnnotations." + directive + " names the directive @" + directive
                        + ", which no annotated element of the schema applies, so it changes nothing.",
                        "directiveAnnotations." + directive, null));
            }
        }
    }

    // a Groovy getter takes the mapped annotations of every implemented interface field, so two annotations of one directive with different values both land on it
    private void groovyConflicts(List<ModelType> models, List<AbstractType> abstractTypes) {
        Map<String, AbstractType> byName = new HashMap<>();
        abstractTypes.forEach(type -> byName.put(type.names().packageName() + "." + type.names().simpleName(), type));
        for (ModelType type : models) {
            for (Field field : type.fields()) {
                if (!field.arguments().isEmpty()) {
                    continue;
                }
                Map<String, Map<String, String>> found = new TreeMap<>();
                collect("", field.directives(), found);
                inherit(field.name(), type.implemented(), byName, new HashSet<>(), found);
                for (Map.Entry<String, Map<String, String>> entry : found.entrySet()) {
                    Map<String, String> sources = entry.getValue();
                    String annotation = AnnotationTemplate.parse(options.directiveAnnotations().get(entry.getKey())).getClassName();
                    if (new HashSet<>(sources.values()).size() > 1 && nonRepeatable.test(annotation)) {
                        diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.CONFLICTING_DIRECTIVE_ANNOTATIONS,
                                "The Groovy model " + type.names().sdlName() + " gets conflicting annotations for @" + entry.getKey()
                                + " on the field '" + type.names().sdlName() + "." + field.sdlName() + "': "
                                + describe(sources, type.names().sdlName())
                                + ". An annotation that is not repeatable cannot appear twice on the getter. Apply the directive with the same"
                                + " arguments everywhere, or only on the field of the type.",
                                "directiveAnnotations." + entry.getKey(), type.origin()));
                    }
                }
            }
        }
    }

    private static String describe(Map<String, String> sources, String owner) {
        List<String> parts = new ArrayList<>();
        sources.forEach((source, annotation) -> parts.add((source.isEmpty() ? owner : source) + " declares " + annotation));
        return String.join("; ", parts);
    }

    private void inherit(String name, List<Names> implemented, Map<String, AbstractType> byName, Set<String> visited,
                         Map<String, Map<String, String>> found) {
        for (Names names : implemented) {
            AbstractType declared = byName.get(names.packageName() + "." + names.simpleName());
            if (declared == null || !visited.add(names.sdlName())) {
                continue;
            }
            for (Field candidate : declared.fields()) {
                if (candidate.name().equals(name)) {
                    collect(names.sdlName(), candidate.directives(), found);
                }
            }
            inherit(name, declared.implemented(), byName, visited, found);
        }
    }

    private void collect(String source, List<AppliedDirective> directives, Map<String, Map<String, String>> found) {
        for (AppliedDirective directive : directives) {
            String text = options.directiveAnnotations().get(directive.name());
            if (text == null || directive.name().equals(DEPRECATED)) {
                continue;
            }
            AnnotationTemplate template = AnnotationTemplate.parse(text);
            if (!directive.arguments().keySet().containsAll(template.getPlaceholders())) {
                continue;
            }
            AnnotationTemplate resolved = template.resolve(directive.arguments());
            found.computeIfAbsent(directive.name(), key -> new TreeMap<>()).put(source, resolved.getClassName() + resolved.getMembers());
        }
    }

    private void inputGuards(String owner, InputField field) {
        for (AppliedDirective directive : field.directives()) {
            String text = options.directiveAnnotations().get(directive.name());
            if (text == null) {
                continue;
            }
            String annotation = AnnotationTemplate.parse(text).getClassName();
            if (GUARD_ANNOTATIONS.contains(annotation)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNENFORCED_INPUT_GUARD,
                        "The directive @" + directive.name() + " on the input field " + owner + "." + field.sdlName() + " ("
                        + field.origin() + ") is mapped by directiveAnnotations." + directive.name() + " to the security annotation "
                        + annotation + ", but input fields are not guarded: nothing checks the annotation when the input is bound."
                        + " Guard the field that takes the input, or check the value in the resolver.",
                        "directiveAnnotations." + directive.name(), field.origin()));
            }
        }
    }

    // the annotation of a type-level guard goes on the generated class only, so the fields of the object type are not guarded
    private void typeGuards(String owner, List<AppliedDirective> directives, Origin origin) {
        for (AppliedDirective directive : directives) {
            String text = options.directiveAnnotations().get(directive.name());
            if (text == null) {
                continue;
            }
            String annotation = AnnotationTemplate.parse(text).getClassName();
            if (GUARD_ANNOTATIONS.contains(annotation)) {
                diagnostics.add(new Diagnostic(Diagnostic.Severity.WARNING, Diagnostic.UNENFORCED_TYPE_GUARD,
                        "The directive @" + directive.name() + " on the object type " + owner + " (" + origin
                        + ") is mapped by directiveAnnotations." + directive.name() + " to the security annotation " + annotation
                        + ", but the annotation goes on the generated class only, so it does not guard the fields of " + owner
                        + ". Put the directive on each field to guard, or on the fields of an interface that the type implements.",
                        "directiveAnnotations." + directive.name(), origin));
            }
        }
    }

    private void fields(String owner, List<Field> fields) {
        for (Field field : fields) {
            if (field.arguments().isEmpty()) {
                site(field.directives(), "the field " + owner + "." + field.sdlName(), field.origin());
            }
        }
    }

    private void site(List<AppliedDirective> directives, String where, Origin origin) {
        for (AppliedDirective directive : directives) {
            String text = options.directiveAnnotations().get(directive.name());
            if (text == null) {
                continue;
            }
            used.add(directive.name());
            Map<String, String> arguments = new LinkedHashMap<>(directive.arguments());
            for (String placeholder : AnnotationTemplate.parse(text).getPlaceholders()) {
                if (!arguments.containsKey(placeholder)) {
                    String message = "The option directiveAnnotations." + directive.name() + " uses the placeholder {{" + placeholder
                            + "}}, but @" + directive.name() + " on " + where + " (" + origin + ") has no argument '" + placeholder
                            + "'. Pass the argument in the schema or remove the placeholder.";
                    if (reported.add(message)) {
                        diagnostics.add(new Diagnostic(Diagnostic.Severity.ERROR, Diagnostic.UNKNOWN_ANNOTATION_PLACEHOLDER, message,
                                "directiveAnnotations." + directive.name(), origin));
                    }
                }
            }
        }
    }

    private void deprecated(List<AppliedDirective> directives, String where, Origin origin) {
        for (AppliedDirective directive : directives) {
            if (directive.name().equals(DEPRECATED)) {
                site(List.of(directive), where, origin);
            }
        }
    }
}
