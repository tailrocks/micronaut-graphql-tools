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
package io.micronaut.graphql.tools.codegen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * The string form of {@link Options}: the one place that knows the key of each component.
 */
final class OptionsForm {

    private static final String SIZE = ".size";
    private static final String TYPE_MAPPINGS = "typeMappings.";
    private static final String DIRECTIVE_ANNOTATIONS = "directiveAnnotations.";
    private static final String SCALAR_WIRE_FORMS = "scalarWireForms.";
    private static final String SCALAR_CODECS = "scalarCodecs.";
    private static final String IDENTIFIER_MAPPINGS = "identifierMappings.";
    private static final String DATA_LOADER_PARAMETERS = "dataLoaderParameters.";

    private OptionsForm() {
    }

    static Map<String, String> toMap(Options o) {
        Options defaults = Options.builder().compatibility(o.compatibility()).build();
        Map<String, String> map = new TreeMap<>();
        put(map, "compatibility", o.compatibility(), Compatibility.NONE);
        put(map, "language", o.language(), defaults.language());
        put(map, "mode", o.mode(), defaults.mode());
        put(map, "packageName", o.packageName(), defaults.packageName());
        put(map, "modelPackage", o.modelPackage(), defaults.modelPackage());
        put(map, "resolverPackage", o.resolverPackage(), defaults.resolverPackage());
        put(map, "namesPackage", o.namesPackage(), defaults.namesPackage());
        put(map, "generatedAnnotation", o.generatedAnnotation(), defaults.generatedAnnotation());
        put(map, "modelStyle", o.modelStyle(), defaults.modelStyle());
        put(map, "interfaceAccessors", o.interfaceAccessors(), defaults.interfaceAccessors());
        putList(map, "interfaceTypes", o.interfaceTypes(), defaults.interfaceTypes());
        put(map, "sealedAbstractTypes", o.sealedAbstractTypes(), defaults.sealedAbstractTypes());
        put(map, "inputOmission", o.inputOmission(), defaults.inputOmission());
        putList(map, "omissionFields", o.omissionFields(), defaults.omissionFields());
        put(map, "typeNamePrefix", o.typeNamePrefix(), defaults.typeNamePrefix());
        put(map, "typeNameSuffix", o.typeNameSuffix(), defaults.typeNameSuffix());
        put(map, "nullableAnnotation", o.nullableAnnotation(), Options.defaultNullableAnnotation(o.language(), o.mode()));
        put(map, "rootContracts", o.rootContracts(), defaults.rootContracts());
        put(map, "contractNameTemplate", o.contractNameTemplate(), defaults.contractNameTemplate());
        put(map, "typeContractNameTemplate", o.typeContractNameTemplate(), defaults.typeContractNameTemplate());
        put(map, "kotlinSuspend", o.kotlinSuspend(), defaults.kotlinSuspend());
        put(map, "subscriptionReturnType", o.subscriptionReturnType(), defaults.subscriptionReturnType());
        put(map, "resolverReturnType", o.resolverReturnType(), defaults.resolverReturnType());
        putList(map, "asyncResolverFields", o.asyncResolverFields(), defaults.asyncResolverFields());
        put(map, "environmentParameter", o.environmentParameter(), defaults.environmentParameter());
        put(map, "throwsException", o.throwsException(), defaults.throwsException());
        put(map, "optionalForNullable", o.optionalForNullable(), defaults.optionalForNullable());
        putList(map, "dataFetcherResultFields", o.dataFetcherResultFields(), defaults.dataFetcherResultFields());
        o.directiveAnnotations().forEach((key, value) -> map.put(DIRECTIVE_ANNOTATIONS + key, value));
        putList(map, "contractAnnotations", o.contractAnnotations(), defaults.contractAnnotations());
        putList(map, "modelAnnotations", o.modelAnnotations(), defaults.modelAnnotations());
        putList(map, "modelInterfaces", o.modelInterfaces(), defaults.modelInterfaces());
        put(map, "typeContracts", o.typeContracts(), defaults.typeContracts());
        putList(map, "resolverFields", o.resolverFields(), defaults.resolverFields());
        put(map, "parameterizedFieldResolvers", o.parameterizedFieldResolvers(), defaults.parameterizedFieldResolvers());
        put(map, "interfaceContracts", o.interfaceContracts(), defaults.interfaceContracts());
        o.typeMappings().forEach((key, value) -> map.put(TYPE_MAPPINGS + key, value));
        put(map, "typeMappingsFromDependencies", o.typeMappingsFromDependencies(), defaults.typeMappingsFromDependencies());
        o.scalarWireForms().forEach((key, value) -> map.put(SCALAR_WIRE_FORMS + key, value));
        put(map, "unmappedScalars", o.unmappedScalars(), defaults.unmappedScalars());
        put(map, "scalarCompatibility", o.scalarCompatibility(), defaults.scalarCompatibility());
        o.scalarCodecs().forEach((key, value) -> map.put(SCALAR_CODECS + key, value));
        o.identifierMappings().forEach((key, value) -> map.put(IDENTIFIER_MAPPINGS + key, value));
        o.dataLoaderParameters().forEach((key, value) -> map.put(DATA_LOADER_PARAMETERS + key, value));
        put(map, "nameConstants", o.nameConstants(), defaults.nameConstants());
        putList(map, "includes", o.includes(), defaults.includes());
        putList(map, "excludes", o.excludes(), defaults.excludes());
        put(map, "commentsAsDescriptions", o.commentsAsDescriptions(), defaults.commentsAsDescriptions());
        putList(map, "operationIncludes", o.operationIncludes(), defaults.operationIncludes());
        putList(map, "operationExcludes", o.operationExcludes(), defaults.operationExcludes());
        put(map, "generateInterface", o.generateInterface(), defaults.generateInterface());
        put(map, "generateClientClass", o.generateClientClass(), defaults.generateClientClass());
        put(map, "clientClass", o.clientClass(), defaults.clientClass());
        put(map, "clientStyle", o.clientStyle(), defaults.clientStyle());
        put(map, "clientPackageLayout", o.clientPackageLayout(), defaults.clientPackageLayout());
        put(map, "operationPackages", o.operationPackages(), defaults.operationPackages());
        put(map, "typePackage", o.typePackage(), defaults.typePackage());
        put(map, "fragmentPackage", o.fragmentPackage(), defaults.fragmentPackage());
        put(map, "clientInterface", o.clientInterface(), defaults.clientInterface());
        put(map, "clientId", o.clientId(), defaults.clientId());
        put(map, "clientSchema", o.clientSchema(), defaults.clientSchema());
        put(map, "duplicateTypes", o.duplicateTypes(), defaults.duplicateTypes());
        put(map, "duplicateOperations", o.duplicateOperations(), defaults.duplicateOperations());
        put(map, "deprecatedRequiredInputs", o.deprecatedRequiredInputs(), defaults.deprecatedRequiredInputs());
        put(map, "generateBindingIndex", o.generateBindingIndex(), defaults.generateBindingIndex());
        put(map, "warningsAsErrors", o.warningsAsErrors(), defaults.warningsAsErrors());
        put(map, "modelFinality", o.modelFinality(), defaults.modelFinality());
        if (o.schemaMaxTokens() != null) {
            map.put("schemaMaxTokens", o.schemaMaxTokens().toString());
        }
        put(map, "beanConstructor", o.beanConstructor(), defaults.beanConstructor());
        put(map, "inputStyle", o.inputStyle(), defaults.inputStyle());
        putList(map, "openInterfaceTypes", o.openInterfaceTypes(), defaults.openInterfaceTypes());
        if (o.referenceDirectory() != null) {
            map.put("referenceDirectory", o.referenceDirectory());
        }
        put(map, "refresh", o.refresh(), defaults.refresh());
        return Collections.unmodifiableMap(new LinkedHashMap<>(map));
    }

    private static void put(Map<String, String> map, String name, Object value, Object defaultValue) {
        if (!value.equals(defaultValue)) {
            map.put(name, value instanceof Enum<?> e ? e.name() : value.toString());
        }
    }

    private static void putList(Map<String, String> map, String name, List<String> value, List<String> defaultValue) {
        if (value.equals(defaultValue)) {
            return;
        }
        map.put(name + SIZE, Integer.toString(value.size()));
        for (int i = 0; i < value.size(); i++) {
            map.put(name + "." + i, value.get(i));
        }
    }

    static OptionsResult fromMap(Map<String, String> map) {
        Reader reader = new Reader(map);
        Options.Builder b = Options.builder();
        reader.enumValue("mode", Mode.values(), b::mode);
        reader.enumValue("compatibility", Compatibility.values(), b::compatibility);
        reader.enumValue("language", Language.values(), b::language);
        reader.string("packageName", b::packageName);
        reader.string("modelPackage", b::modelPackage);
        reader.string("resolverPackage", b::resolverPackage);
        reader.string("namesPackage", b::namesPackage);
        reader.string("generatedAnnotation", b::generatedAnnotation);
        reader.enumValue("modelStyle", ModelStyle.values(), b::modelStyle);
        reader.enumValue("interfaceAccessors", InterfaceAccessors.values(), b::interfaceAccessors);
        reader.list("interfaceTypes", b::interfaceTypes);
        reader.enumValue("sealedAbstractTypes", SealedAbstractTypes.values(), b::sealedAbstractTypes);
        reader.enumValue("inputOmission", InputOmission.values(), b::inputOmission);
        reader.list("omissionFields", b::omissionFields);
        reader.string("typeNamePrefix", b::typeNamePrefix);
        reader.string("typeNameSuffix", b::typeNameSuffix);
        reader.string("nullableAnnotation", b::nullableAnnotation);
        reader.enumValue("rootContracts", RootContracts.values(), b::rootContracts);
        reader.string("contractNameTemplate", b::contractNameTemplate);
        reader.string("typeContractNameTemplate", b::typeContractNameTemplate);
        reader.bool("kotlinSuspend", b::kotlinSuspend);
        reader.string("subscriptionReturnType", b::subscriptionReturnType);
        reader.string("resolverReturnType", b::resolverReturnType);
        reader.list("asyncResolverFields", b::asyncResolverFields);
        reader.bool("environmentParameter", b::environmentParameter);
        reader.bool("throwsException", b::throwsException);
        reader.bool("optionalForNullable", b::optionalForNullable);
        reader.list("dataFetcherResultFields", b::dataFetcherResultFields);
        reader.keyed(DIRECTIVE_ANNOTATIONS, b::directiveAnnotations);
        reader.list("contractAnnotations", b::contractAnnotations);
        reader.list("modelAnnotations", b::modelAnnotations);
        reader.list("modelInterfaces", b::modelInterfaces);
        reader.enumValue("typeContracts", TypeContracts.values(), b::typeContracts);
        reader.list("resolverFields", b::resolverFields);
        reader.bool("parameterizedFieldResolvers", b::parameterizedFieldResolvers);
        reader.bool("interfaceContracts", b::interfaceContracts);
        reader.keyed(TYPE_MAPPINGS, b::typeMappings);
        reader.bool("typeMappingsFromDependencies", b::typeMappingsFromDependencies);
        reader.keyed(SCALAR_WIRE_FORMS, b::scalarWireForms);
        reader.enumValue("unmappedScalars", UnmappedScalars.values(), b::unmappedScalars);
        reader.enumValue("scalarCompatibility", ScalarCompatibility.values(), b::scalarCompatibility);
        reader.keyed(SCALAR_CODECS, b::scalarCodecs);
        reader.keyed(IDENTIFIER_MAPPINGS, b::identifierMappings);
        reader.keyed(DATA_LOADER_PARAMETERS, b::dataLoaderParameters);
        reader.enumValue("nameConstants", NameConstants.values(), b::nameConstants);
        reader.list("includes", b::includes);
        reader.list("excludes", b::excludes);
        reader.bool("commentsAsDescriptions", b::commentsAsDescriptions);
        reader.list("operationIncludes", b::operationIncludes);
        reader.list("operationExcludes", b::operationExcludes);
        reader.bool("generateInterface", b::generateInterface);
        reader.bool("generateClientClass", b::generateClientClass);
        reader.string("clientClass", b::clientClass);
        reader.enumValue("clientStyle", ClientStyle.values(), b::clientStyle);
        reader.enumValue("clientPackageLayout", ClientPackageLayout.values(), b::clientPackageLayout);
        reader.enumValue("operationPackages", OperationPackages.values(), b::operationPackages);
        reader.string("typePackage", b::typePackage);
        reader.string("fragmentPackage", b::fragmentPackage);
        reader.string("clientInterface", b::clientInterface);
        reader.string("clientId", b::clientId);
        reader.string("clientSchema", b::clientSchema);
        reader.enumValue("duplicateTypes", DuplicateTypes.values(), b::duplicateTypes);
        reader.enumValue("duplicateOperations", DuplicateOperations.values(), b::duplicateOperations);
        reader.enumValue("deprecatedRequiredInputs", DeprecatedRequiredInputs.values(), b::deprecatedRequiredInputs);
        reader.bool("generateBindingIndex", b::generateBindingIndex);
        reader.integer("schemaMaxTokens", b::schemaMaxTokens);
        reader.bool("warningsAsErrors", b::warningsAsErrors);
        reader.enumValue("modelFinality", ModelFinality.values(), b::modelFinality);
        reader.enumValue("beanConstructor", BeanConstructor.values(), b::beanConstructor);
        reader.enumValue("inputStyle", InputStyle.values(), b::inputStyle);
        reader.list("openInterfaceTypes", b::openInterfaceTypes);
        reader.string("referenceDirectory", b::referenceDirectory);
        reader.bool("refresh", b::refresh);
        reader.rejectUnknown();
        return new OptionsResult(b.build(), reader.diagnostics);
    }

    private static final class Reader {

        private final Map<String, String> map;
        private final Set<String> known = new HashSet<>();
        private final List<Diagnostic> diagnostics = new ArrayList<>();

        Reader(Map<String, String> source) {
            this.map = new TreeMap<>();
            source.forEach((key, value) -> {
                if (key != null) {
                    map.put(key, value);
                }
            });
        }

        private String take(String key) {
            known.add(key);
            if (!map.containsKey(key)) {
                return null;
            }
            String value = map.get(key);
            if (value == null) {
                invalid(key, "The option " + key + " has no value.");
            }
            return value;
        }

        private void invalid(String name, String message) {
            diagnostics.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, name, message));
        }

        void string(String name, Consumer<String> sink) {
            String value = take(name);
            if (value != null) {
                sink.accept(value);
            }
        }

        void bool(String name, Consumer<Boolean> sink) {
            String value = take(name);
            if (value == null) {
                return;
            }
            if (value.equals("true") || value.equals("false")) {
                sink.accept(Boolean.parseBoolean(value));
            } else {
                invalid(name, "The option " + name + " must be true or false, not '" + value + "'.");
            }
        }

        void integer(String name, Consumer<Integer> sink) {
            String value = take(name);
            if (value == null) {
                return;
            }
            try {
                sink.accept(Integer.valueOf(value));
            } catch (NumberFormatException e) {
                invalid(name, "The option " + name + " must be a whole number, not '" + value + "'.");
            }
        }

        <E extends Enum<E>> void enumValue(String name, E[] values, Consumer<E> sink) {
            String value = take(name);
            if (value == null) {
                return;
            }
            for (E candidate : values) {
                if (candidate.name().equalsIgnoreCase(value)) {
                    sink.accept(candidate);
                    return;
                }
            }
            invalid(name, "The option " + name + " must be one of " + Arrays.stream(values).map(Enum::name).toList()
                    + ", not '" + value + "'.");
        }

        void list(String name, Consumer<List<String>> sink) {
            String sizeKey = name + SIZE;
            String sizeText = take(sizeKey);
            if (sizeText == null) {
                for (String key : map.keySet()) {
                    if (key.startsWith(name + ".") && isIndex(key.substring(name.length() + 1))) {
                        known.add(key);
                        diagnostics.add(Diagnostic.optionError(Diagnostic.MISSING_OPTION, sizeKey,
                                "The option " + key + " needs " + sizeKey + ", the number of elements of " + name + "."));
                    }
                }
                return;
            }
            int size;
            try {
                size = Integer.parseInt(sizeText);
            } catch (NumberFormatException e) {
                size = -1;
            }
            if (size < 0) {
                invalid(sizeKey, "The option " + sizeKey + " must be a number that is not negative, not '" + sizeText + "'.");
                return;
            }
            List<String> elements = new ArrayList<>();
            boolean complete = true;
            for (int i = 0; i < size; i++) {
                String key = name + "." + i;
                String element = take(key);
                if (element == null) {
                    complete = false;
                    if (!map.containsKey(key)) {
                        diagnostics.add(Diagnostic.optionError(Diagnostic.MISSING_OPTION, key,
                                "The option " + key + " is missing: " + sizeKey + " is " + size + "."));
                    }
                } else {
                    elements.add(element);
                }
            }
            if (complete) {
                sink.accept(elements);
            }
        }

        void keyed(String prefix, Consumer<Map<String, String>> sink) {
            Map<String, String> mappings = new TreeMap<>();
            for (Map.Entry<String, String> entry : map.entrySet()) {
                String key = entry.getKey();
                if (key.startsWith(prefix)) {
                    known.add(key);
                    if (entry.getValue() == null) {
                        invalid(key, "The option " + key + " has no value.");
                    } else {
                        mappings.put(key.substring(prefix.length()), entry.getValue());
                    }
                }
            }
            sink.accept(mappings);
        }

        void rejectUnknown() {
            map.keySet().stream().filter(key -> !known.contains(key)).forEach(key ->
                    diagnostics.add(Diagnostic.optionError(Diagnostic.UNKNOWN_OPTION, key,
                            "The key " + key + " is not an option of the code generator.")));
        }

        private static boolean isIndex(String text) {
            return !text.isEmpty() && text.chars().allMatch(Character::isDigit);
        }
    }
}
