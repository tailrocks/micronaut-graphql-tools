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

import io.micronaut.graphql.tools.codegen.internal.DataLoaderParameters;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The rules of {@link Options#validate()}. Every finding names the option it is about.
 */
final class OptionsValidator {

    private static final Pattern GRAPHQL_NAME = Pattern.compile("[_A-Za-z][_0-9A-Za-z]*");
    private static final Pattern RESOLVER_SELECTOR = Pattern.compile("(@?[_A-Za-z][_0-9A-Za-z]*)|([_A-Za-z][_0-9A-Za-z]*\\.[_A-Za-z][_0-9A-Za-z]*)");
    private static final Pattern RESULT_SELECTOR = Pattern.compile("[_A-Za-z][_0-9A-Za-z]*\\.[_A-Za-z][_0-9A-Za-z]*(\\[])?");
    private static final Pattern OMISSION_SELECTOR = Pattern.compile("([_A-Za-z][_0-9A-Za-z]*|\\*)\\.([_A-Za-z][_0-9A-Za-z]*|\\*)");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]*)}");
    private static final List<String> PLACEHOLDERS = List.of("Field", "Operation");
    private static final List<String> TYPE_PLACEHOLDERS = List.of("Type", "Field");

    private final Options options;
    private final List<Diagnostic> found = new ArrayList<>();

    private OptionsValidator(Options options) {
        this.options = options;
    }

    static List<Diagnostic> validate(Options options) {
        OptionsValidator validator = new OptionsValidator(options);
        validator.check();
        return List.copyOf(validator.found);
    }

    private void invalid(String option, String message) {
        found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, option, message));
    }

    private void check() {
        if (options.packageName().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.MISSING_OPTION, "packageName", "The option packageName is required."));
        } else {
            qualifiedName("packageName", options.packageName());
        }
        optionalQualifiedName("modelPackage", options.modelPackage());
        optionalQualifiedName("typePackage", options.typePackage());
        optionalQualifiedName("fragmentPackage", options.fragmentPackage());
        optionalQualifiedName("resolverPackage", options.resolverPackage());
        optionalQualifiedName("namesPackage", options.namesPackage());
        optionalQualifiedName("generatedAnnotation", options.generatedAnnotation());
        optionalQualifiedName("nullableAnnotation", options.nullableAnnotation());
        qualifiedName("subscriptionReturnType", options.subscriptionReturnType());
        affix("typeNamePrefix", options.typeNamePrefix(), true);
        affix("typeNameSuffix", options.typeNameSuffix(), false);
        for (int i = 0; i < options.interfaceTypes().size(); i++) {
            String name = options.interfaceTypes().get(i);
            if (!GRAPHQL_NAME.matcher(name.startsWith("@") ? name.substring(1) : name).matches()) {
                invalid("interfaceTypes." + i, "The option interfaceTypes." + i + " must be an SDL type name or a directive name with a leading @, not '" + name + "'.");
            }
        }
        for (int i = 0; i < options.omissionFields().size(); i++) {
            String selector = options.omissionFields().get(i);
            if (!OMISSION_SELECTOR.matcher(selector).matches()) {
                invalid("omissionFields." + i, "The option omissionFields." + i + " must be Type.field, where either part may be '*', not '" + selector + "'.");
            }
        }
        for (int i = 0; i < options.resolverFields().size(); i++) {
            String selector = options.resolverFields().get(i);
            if (!RESOLVER_SELECTOR.matcher(selector).matches()) {
                invalid("resolverFields." + i, "The option resolverFields." + i
                        + " must be an SDL type name, Type.field or a directive name with a leading @, not '" + selector + "'.");
            }
        }
        returnOptions();
        annotationOptions();
        modelInterfaceOptions();
        beanOptions();
        referenceOptions();
        if (options.typeContracts() == TypeContracts.NONE && !options.resolverFields().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "resolverFields",
                    "The option resolverFields selects fields for a type contract, so it needs typeContracts PER_TYPE or PER_FIELD, not NONE."));
        }
        if (options.inputOmission() == InputOmission.NONE && !options.omissionFields().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "omissionFields",
                    "The option omissionFields selects input fields for inputOmission ARGUMENT_VALUE, so it needs inputOmission ARGUMENT_VALUE, not NONE."));
        }
        template("contractNameTemplate", options.contractNameTemplate(), PLACEHOLDERS);
        if (!options.typeContractNameTemplate().isEmpty()) {
            template("typeContractNameTemplate", options.typeContractNameTemplate(),
                    options.typeContracts() == TypeContracts.PER_FIELD ? TYPE_PLACEHOLDERS : List.of("Type"));
        }
        for (Map.Entry<String, String> mapping : options.typeMappings().entrySet()) {
            typeMapping(mapping.getKey(), mapping.getValue());
        }
        for (Map.Entry<String, String> form : options.scalarWireForms().entrySet()) {
            scalarWireForm(form.getKey(), form.getValue());
        }
        if (options.mode() != Mode.CLIENT && !options.scalarWireForms().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "scalarWireForms",
                    "The option scalarWireForms is the wire form of a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        if (options.mode() != Mode.CLIENT && options.scalarCompatibility() != ScalarCompatibility.NONE) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "scalarCompatibility",
                    "The option scalarCompatibility is the wire profile of a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        if (options.mode() == Mode.CLIENT && !options.dataFetcherResultFields().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "dataFetcherResultFields",
                    "The option dataFetcherResultFields wraps the methods of resolver contracts and the properties of generated object types,"
                    + " so it needs mode SERVER, not CLIENT: a client model never holds a DataFetcherResult."));
        }
        for (Map.Entry<String, String> codec : options.scalarCodecs().entrySet()) {
            scalarCodec(codec.getKey(), codec.getValue());
        }
        if (options.mode() != Mode.CLIENT && !options.scalarCodecs().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "scalarCodecs",
                    "The option scalarCodecs is the codec of a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        for (Map.Entry<String, String> mapping : options.identifierMappings().entrySet()) {
            identifierMapping(mapping.getKey(), mapping.getValue());
        }
        if (options.mode() != Mode.SERVER && !options.identifierMappings().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "identifierMappings",
                    "The option identifierMappings names the members of a server model, so it needs mode SERVER, not " + options.mode() + "."));
        }
        for (Map.Entry<String, String> parameter : options.dataLoaderParameters().entrySet()) {
            dataLoaderParameter(parameter.getKey(), parameter.getValue());
        }
        if (options.mode() != Mode.SERVER && !options.dataLoaderParameters().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "dataLoaderParameters",
                    "The option dataLoaderParameters adds a parameter to the methods of a resolver contract, so it needs mode SERVER, not "
                    + options.mode() + "."));
        }
        if (options.generateBindingIndex() && !options.dataLoaderParameters().isEmpty()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "dataLoaderParameters",
                    "The option dataLoaderParameters cannot be combined with generateBindingIndex yet: the binding index does not bind a"
                    + " DataLoader parameter."));
        }
        if (options.mode() != Mode.CLIENT && options.unmappedScalars() != UnmappedScalars.ERROR) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "unmappedScalars",
                    "The option unmappedScalars is the rule of a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        patterns("includes", options.includes());
        patterns("excludes", options.excludes());
        patterns("operationIncludes", options.operationIncludes());
        patterns("operationExcludes", options.operationExcludes());
        if (options.operationIncludes().isEmpty()) {
            invalid("operationIncludes", "The option operationIncludes selects no operation document: it has no glob.");
        }
        if (options.includes().isEmpty()) {
            invalid("includes", "The option includes selects no schema file: it has no glob.");
        }
        if (!JavaNames.isIdentifier(options.clientInterface())) {
            invalid("clientInterface", "The option clientInterface must be a Java identifier, not '" + options.clientInterface() + "'.");
        }
        if (options.generateInterface() && options.mode() != Mode.CLIENT) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "generateInterface",
                    "The option generateInterface generates a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        if (options.generateClientClass() && options.mode() != Mode.CLIENT) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "generateClientClass",
                    "The option generateClientClass generates a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        if (!options.clientClass().isEmpty() && !JavaNames.isIdentifier(options.clientClass())) {
            invalid("clientClass", "The option clientClass must be a Java identifier, not '" + options.clientClass() + "'.");
        }
        if (!options.clientClass().isEmpty() && !options.generateClientClass()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "clientClass",
                    "The option clientClass names the generated client class, so it needs generateClientClass."));
        }
        if (options.clientStyle() != ClientStyle.DEFAULT && options.mode() != Mode.CLIENT) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "clientStyle",
                    "The option clientStyle " + options.clientStyle() + " shapes a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        packageLayout();
        if (options.kotlinSuspend() && options.language() != Language.KOTLIN) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "kotlinSuspend",
                    "The option kotlinSuspend needs language KOTLIN, not " + options.language() + "."));
        }
        if (options.subscriptionReturnType().equals(Options.KOTLIN_FLOW) && options.language() != Language.KOTLIN) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "subscriptionReturnType",
                    "The option subscriptionReturnType " + Options.KOTLIN_FLOW + " is a Kotlin type, so it needs language KOTLIN, not "
                    + options.language() + "."));
        }
        if (options.modelFinality() == ModelFinality.OPEN && (options.mode() != Mode.SERVER || options.modelStyle() != ModelStyle.BEAN
                || options.language() == Language.GROOVY)) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "modelFinality",
                    "The option modelFinality OPEN opens the bean models of a server, so it needs mode SERVER, modelStyle BEAN and language JAVA or KOTLIN, not "
                            + options.mode() + ", " + options.modelStyle() + " and " + options.language() + "."));
        }
        if (options.schemaMaxTokens() != null && options.schemaMaxTokens() < 1) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, "schemaMaxTokens",
                    "The option schemaMaxTokens must be positive, not " + options.schemaMaxTokens() + "."));
        }
        if (options.mode() != Mode.CLIENT && options.duplicateOperations() != DuplicateOperations.ERROR) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "duplicateOperations",
                    "The option duplicateOperations applies to the operation documents of a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        if (options.mode() != Mode.CLIENT && options.deprecatedRequiredInputs() != DeprecatedRequiredInputs.ERROR) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "deprecatedRequiredInputs",
                    "The option deprecatedRequiredInputs applies to the schema check of a client, so it needs mode CLIENT, not " + options.mode() + "."));
        }
        if (options.generateBindingIndex() && options.mode() != Mode.SERVER) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "generateBindingIndex",
                    "The option generateBindingIndex emits a runtime index for a server, so it needs mode SERVER, not "
                            + options.mode() + "."));
        }
        if (options.mode() == Mode.CLIENT && options.compatibility() == Compatibility.THIRD_PARTY_CODEGEN) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "compatibility",
                    "The option compatibility " + options.compatibility() + " is a preset of the code of a server, so it needs mode SERVER, not CLIENT."));
        }
        if (options.mode() != Mode.CLIENT && options.compatibility() == Compatibility.GENERATED_TYPES_CLIENT) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "compatibility",
                    "The option compatibility " + options.compatibility() + " is a preset of the code of a client, so it needs mode CLIENT, not "
                            + options.mode() + "."));
        }
        if (options.mode() == Mode.CLIENT && options.inputOmission() != InputOmission.NONE) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "inputOmission",
                    "The option inputOmission " + options.inputOmission() + " applies to the inputs of a server, not to mode CLIENT."));
        }
        if (options.mode() == Mode.CLIENT && options.language() != Language.JAVA) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "mode",
                    "The option mode CLIENT generates Java only, so language must be JAVA, not " + options.language() + "."));
        }
    }

    // the options of the package layout shape the legacy client style, and the packages of a layout that is not split have no use
    private void packageLayout() {
        boolean legacy = options.mode() == Mode.CLIENT && options.clientStyle() == ClientStyle.APOLLO_LEGACY;
        String need = "it needs mode CLIENT and clientStyle APOLLO_LEGACY, not mode " + options.mode() + " and clientStyle "
                + options.clientStyle() + ".";
        if (!legacy && options.clientPackageLayout() != ClientPackageLayout.FLAT) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "clientPackageLayout",
                    "The option clientPackageLayout " + options.clientPackageLayout() + " lays out the legacy client style, so " + need));
        }
        if (!legacy && options.operationPackages() != OperationPackages.MODEL) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "operationPackages",
                    "The option operationPackages " + options.operationPackages() + " lays out the legacy client style, so " + need));
        }
        if (options.clientPackageLayout() != ClientPackageLayout.SPLIT) {
            for (String[] option : new String[][] {{"typePackage", options.typePackage()}, {"fragmentPackage", options.fragmentPackage()}}) {
                if (!option[1].isEmpty()) {
                    found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, option[0], "The option " + option[0]
                            + " is the package of a split client, so it needs clientPackageLayout SPLIT, not " + options.clientPackageLayout() + "."));
                }
            }
        }
    }

    private void optionalQualifiedName(String option, String value) {
        if (!value.isEmpty()) {
            qualifiedName(option, value);
        }
    }

    private void returnOptions() {
        String returned = options.resolverReturnType();
        boolean keyword = returned.equals(Options.RESOLVER_RETURN_PLAIN) || returned.equals(Options.RESOLVER_RETURN_COMPLETION_STAGE);
        if (!keyword && !(returned.indexOf('.') > 0 && JavaNames.isQualifiedName(returned))) {
            invalid("resolverReturnType", "The option resolverReturnType must be PLAIN, COMPLETION_STAGE or the qualified name of a class"
                    + " such as java.util.concurrent.CompletableFuture, not '" + returned + "'.");
        }
        for (int i = 0; i < options.asyncResolverFields().size(); i++) {
            String selector = options.asyncResolverFields().get(i);
            if (!RESOLVER_SELECTOR.matcher(selector).matches()) {
                invalid("asyncResolverFields." + i, "The option asyncResolverFields." + i
                        + " must be an SDL type name, Type.field or a directive name with a leading @, not '" + selector + "'.");
            }
        }
        for (int i = 0; i < options.dataFetcherResultFields().size(); i++) {
            String selector = options.dataFetcherResultFields().get(i);
            if (!RESULT_SELECTOR.matcher(selector).matches()) {
                invalid("dataFetcherResultFields." + i, "The option dataFetcherResultFields." + i
                        + " must be Type.field or Type.field[], not '" + selector + "'.");
            }
        }
        if (!options.asyncResolverFields().isEmpty() && !returned.equals(Options.RESOLVER_RETURN_PLAIN)) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "asyncResolverFields",
                    "The option asyncResolverFields selects the fields that are asynchronous while the others are not, so it needs"
                    + " resolverReturnType PLAIN, not '" + returned + "'."));
        }
        if (options.kotlinSuspend() && (!returned.equals(Options.RESOLVER_RETURN_PLAIN) || !options.asyncResolverFields().isEmpty())) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "kotlinSuspend",
                    "The option kotlinSuspend is the asynchronous form of a Kotlin method, so it cannot be combined with"
                    + " resolverReturnType other than PLAIN or with asyncResolverFields."));
        }
    }

    private void annotationOptions() {
        for (Map.Entry<String, String> entry : options.directiveAnnotations().entrySet()) {
            String option = "directiveAnnotations." + entry.getKey();
            if (!GRAPHQL_NAME.matcher(entry.getKey()).matches()) {
                invalid(option, "The option " + option + " must be keyed by a directive name without @, not '" + entry.getKey() + "'.");
            } else {
                annotation(option, entry.getValue(), true);
            }
        }
        for (int i = 0; i < options.contractAnnotations().size(); i++) {
            annotation("contractAnnotations." + i, options.contractAnnotations().get(i), false);
        }
        for (int i = 0; i < options.modelAnnotations().size(); i++) {
            annotation("modelAnnotations." + i, options.modelAnnotations().get(i), false);
        }
        boolean any = !options.directiveAnnotations().isEmpty() || !options.contractAnnotations().isEmpty()
                || !options.modelAnnotations().isEmpty();
        if (any && options.mode() == Mode.CLIENT) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "mode",
                    "The options directiveAnnotations, contractAnnotations and modelAnnotations annotate the code of a server, so they need mode SERVER, not CLIENT."));
        }
    }

    private void modelInterfaceOptions() {
        Set<String> listed = new HashSet<>();
        Set<String> repeated = new HashSet<>();
        for (int i = 0; i < options.modelInterfaces().size(); i++) {
            String name = options.modelInterfaces().get(i);
            if (name.isEmpty()) {
                invalid("modelInterfaces", "modelInterfaces: entry " + (i + 1) + " is empty");
            } else if (name.indexOf('.') < 1 || !JavaNames.isQualifiedName(name)) {
                invalid("modelInterfaces", "modelInterfaces: '" + name + "' is not a valid qualified name");
            } else if (!listed.add(name) && repeated.add(name)) {
                invalid("modelInterfaces", "modelInterfaces: '" + name + "' is listed more than once");
            }
        }
        if (!options.modelInterfaces().isEmpty() && options.mode() == Mode.CLIENT) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "mode",
                    "modelInterfaces: the option adds interfaces to the models of a server, so it needs mode SERVER, not CLIENT"));
        }
    }

    private void referenceOptions() {
        if (options.referenceDirectory() != null && options.referenceDirectory().isBlank()) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_VALUE, "referenceDirectory",
                    "The option referenceDirectory is blank; set the directory of the reviewed sources, or remove the option."));
        }
        if (options.refresh() && options.referenceDirectory() == null) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "refresh",
                    "The option refresh rewrites the reference directory, so it needs referenceDirectory."));
        }
    }

    private void beanOptions() {
        if (options.beanConstructor() == BeanConstructor.ALL_ARGS && options.modelStyle() == ModelStyle.RECORD) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "beanConstructor",
                    "The option beanConstructor ALL_ARGS adds a constructor to a bean, so it needs modelStyle BEAN, not RECORD: a record already has its canonical constructor."));
        }
        if (options.mode() == Mode.CLIENT && options.beanConstructor() != BeanConstructor.NONE) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "beanConstructor",
                    "The option beanConstructor " + options.beanConstructor() + " applies to the models of a server, not to mode CLIENT."));
        }
        if (options.mode() == Mode.CLIENT && options.interfaceAccessors() != InterfaceAccessors.FOLLOW_MODEL_STYLE) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "interfaceAccessors",
                    "The option interfaceAccessors " + options.interfaceAccessors() + " applies to the interfaces of a server, not to mode CLIENT."));
        }
        if (options.mode() == Mode.CLIENT && options.inputStyle() != InputStyle.RECORD) {
            found.add(Diagnostic.optionError(Diagnostic.INVALID_OPTION_COMBINATION, "inputStyle",
                    "The option inputStyle " + options.inputStyle() + " applies to the inputs of a server, not to mode CLIENT."));
        }
    }

    private void annotation(String option, String text, boolean placeholders) {
        String problem = AnnotationTemplate.problem(text);
        if (problem != null) {
            invalid(option, "The option " + option + " is not an annotation: " + problem);
        } else if (!placeholders && !AnnotationTemplate.parse(text).getPlaceholders().isEmpty()) {
            invalid(option, "The option " + option + " has a placeholder, which only directiveAnnotations resolves: '" + text + "'.");
        }
    }

    private void qualifiedName(String option, String value) {
        if (!JavaNames.isQualifiedName(value)) {
            invalid(option, "The option " + option + " must be a qualified Java name such as com.example.Name, not '" + value + "'.");
        }
    }

    private void affix(String option, String value, boolean prefix) {
        boolean valid = value.isEmpty() || !prefix || Character.isJavaIdentifierStart(value.codePointAt(0));
        if (!valid || !value.codePoints().allMatch(Character::isJavaIdentifierPart)) {
            invalid(option, "The option " + option + " must hold only characters of a Java identifier"
                    + (prefix ? " and start with a letter, '_' or '$'" : "") + ", not '" + value + "'.");
        }
    }

    private void template(String option, String template, List<String> placeholders) {
        Matcher matcher = PLACEHOLDER.matcher(template);
        boolean known = true;
        while (matcher.find()) {
            if (!placeholders.contains(matcher.group(1))) {
                known = false;
                invalid(option, "The option " + option + " has the unknown placeholder {" + matcher.group(1)
                        + "}; the placeholders are " + placeholders.stream().map(p -> "{" + p + "}").toList() + ".");
            }
        }
        if (known && !JavaNames.isIdentifier(PLACEHOLDER.matcher(template).replaceAll("X"))) {
            invalid(option, "The option " + option + " must give a Java identifier, not '" + template + "'.");
        }
    }

    private void typeMapping(String key, String value) {
        String option = "typeMappings." + key;
        String[] parts = key.split("\\.", -1);
        boolean valid = parts.length <= 2 && Arrays.stream(parts).allMatch(part -> GRAPHQL_NAME.matcher(part).matches());
        if (!valid) {
            invalid(option, "The option " + option + " must have an SDL name or Type.field as its key, not '" + key + "'.");
        }
        if (!JavaNames.isQualifiedName(value)) {
            invalid(option, "The option " + option + " must be a qualified class name, not '" + value + "'.");
        }
    }

    private void scalarWireForm(String key, String value) {
        String option = "scalarWireForms." + key;
        if (!GRAPHQL_NAME.matcher(key).matches()) {
            invalid(option, "The option " + option + " must have an SDL name as its key, not '" + key + "'.");
        }
        if (Arrays.stream(ScalarWireForm.values()).noneMatch(form -> form.name().equals(value))) {
            invalid(option, "The option " + option + " must be one of " + Arrays.toString(ScalarWireForm.values()) + ", not '" + value + "'.");
        }
    }

    private void scalarCodec(String key, String value) {
        String option = "scalarCodecs." + key;
        if (!GRAPHQL_NAME.matcher(key).matches()) {
            invalid(option, "The option " + option + " must have an SDL name as its key, not '" + key + "'.");
        }
        if (!JavaNames.isQualifiedName(value)) {
            invalid(option, "The option " + option + " must be a qualified class name, not '" + value + "'.");
        }
    }

    private void identifierMapping(String key, String value) {
        String option = "identifierMappings." + key;
        String[] parts = key.split("\\.", -1);
        boolean named = parts.length == 2 || parts.length == 3;
        for (String part : parts) {
            named &= GRAPHQL_NAME.matcher(part).matches();
        }
        if (!named) {
            invalid(option, "The option " + option + " must have Type.name or Type.field.argument as its key, not '" + key + "'.");
        }
        if (!JavaNames.isIdentifier(value)) {
            invalid(option, "The option " + option + " must be a Java identifier that is not a keyword, not '" + value + "'.");
        }
    }

    private void dataLoaderParameter(String key, String value) {
        String option = "dataLoaderParameters." + key;
        String[] parts = key.split("\\.", -1);
        boolean named = parts.length == 2;
        for (String part : parts) {
            named &= GRAPHQL_NAME.matcher(part).matches();
        }
        if (!named) {
            invalid(option, "The option " + option + " must have Type.field as its key, not '" + key + "'.");
        }
        DataLoaderParameters parsed = DataLoaderParameters.parse(value);
        if (parsed == null || !JavaNames.isIdentifier(parsed.name()) || !JavaNames.isQualifiedName(parsed.key())
                || !JavaNames.isQualifiedName(parsed.value())) {
            invalid(option, "The option " + option + " must be loaderName<Key, Value>, with a Java identifier as the loader name and a"
                    + " class name for the key and the value, not '" + value + "'.");
        }
    }

    private void patterns(String option, List<String> globs) {
        for (int i = 0; i < globs.size(); i++) {
            if (globs.get(i).isBlank()) {
                invalid(option + "." + i, "The option " + option + "." + i + " must be a glob, not empty.");
            }
        }
    }
}
