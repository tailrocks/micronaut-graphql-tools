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

import java.util.Objects;

/**
 * A finding of the generator or of the options: it names the option or the schema element that is wrong and, for a schema, its
 * location. An invalid option is never an exception; it is a diagnostic.
 *
 * @param severity   whether the finding stops the generation
 * @param code       a stable code, one of the constants of this record
 * @param message    what is wrong and how to fix it, naming the option or the schema element
 * @param optionName the name of the option the finding is about, or {@code null} when it is not about an option
 * @param origin     where in a schema file the finding is, or {@code null} when it is not about a schema file
 */
public record Diagnostic(Severity severity, String code, String message, String optionName, Origin origin) {

    /** The code of a key that is not an option. */
    public static final String UNKNOWN_OPTION = "unknown-option";

    /** The code of an option value that cannot be read: an unknown enum constant, a number or a boolean that does not parse. */
    public static final String INVALID_OPTION_VALUE = "invalid-option-value";

    /** The code of a required option that is not set, or of a part of a list that is missing. */
    public static final String MISSING_OPTION = "missing-option";

    /** The code of options that are valid alone and invalid together. */
    public static final String INVALID_OPTION_COMBINATION = "invalid-option-combination";

    /** The code of a schema file that does not exist or cannot be read. */
    public static final String SCHEMA_FILE_UNREADABLE = "schema-file-unreadable";

    /** The code of a schema file that is not valid GraphQL syntax. */
    public static final String SCHEMA_SYNTAX_ERROR = "schema-syntax-error";

    /** The code of a schema directory without a schema file that the options {@code includes} and {@code excludes} select. */
    public static final String NO_SCHEMA_FILES = "no-schema-files";

    /** The code of a type, a field, an argument, an enum value or a root operation that two places define. */
    public static final String DUPLICATE_DEFINITION = "duplicate-definition";

    /** The code of a type extension whose base definition is in no schema file. */
    public static final String EXTENSION_WITHOUT_BASE = "extension-without-base";

    /** The code of a type extension of another kind than its base definition, such as an {@code extend type} of an enum. */
    public static final String EXTENSION_KIND_MISMATCH = "extension-kind-mismatch";

    /** The code of a type that a field, an argument, a union, an interface or a root operation names and that is defined nowhere. */
    public static final String UNKNOWN_TYPE = "unknown-type";

    /** The code of a custom scalar without an entry in {@code typeMappings}. */
    public static final String UNMAPPED_SCALAR = "unmapped-scalar";

    /** The code of a type, field, argument or enum value name that is a keyword of the output language. */
    public static final String RESERVED_NAME = "reserved-name";

    /** The code of a type that implements something other than an interface, such as an object type. */
    public static final String INVALID_IMPLEMENTS = "invalid-implements";

    /** The code of a union member that is not an object type. */
    public static final String INVALID_UNION_MEMBER = "invalid-union-member";

    /** The code of a resolver contract name, from {@code contractNameTemplate}, that is a root type name. */
    public static final String RESERVED_CONTRACT_NAME = "reserved-contract-name";

    /**
     * The code of a generated client method whose signature conflicts with {@code java.lang.Object}, or a field name that a record
     * component or a bean property cannot have because {@code java.lang.Object} has it.
     */
    public static final String OBJECT_METHOD_NAME = "object-method-name";

    /** The code of two schema elements, or an element and a generated helper or Java platform class, that generate the same class name. */
    public static final String NAME_COLLISION = "name-collision";

    /**
     * The code of two names of a client input type, variables type or result model that generate the same Java name, two operations that
     * generate the same client-interface method name, and, in the style {@code APOLLO_LEGACY}, of a request class that has the name of
     * another generated type or of a schema type. An error.
     */
    public static final String CLIENT_NAME_COLLISION = "client-name-collision";

    /** The code of a field or argument whose type is a root operation type, which has no model. */
    public static final String ROOT_TYPE_REFERENCE = "root-type-reference";

    /** The code of a {@code typeMappings} entry that names no type or field of the schema. A warning. */
    public static final String UNUSED_TYPE_MAPPING = "unused-type-mapping";

    /**
     * The code of an {@code interfaceTypes} entry that names no object type, or an {@code openInterfaceTypes} entry that names no
     * interface type, of the schema. A warning.
     */
    public static final String UNUSED_INTERFACE_TYPE = "unused-interface-type";

    /** The code of an {@code omissionFields} entry that selects no nullable field of an input type. A warning. */
    public static final String UNUSED_OMISSION_FIELD = "unused-omission-field";

    /** The code of a {@code resolverFields} entry that selects no field that a type contract can resolve. A warning. */
    public static final String UNUSED_RESOLVER_FIELD = "unused-resolver-field";

    /** The code of an {@code asyncResolverFields} entry that selects no field of a contract method. A warning. */
    public static final String UNUSED_ASYNC_RESOLVER_FIELD = "unused-async-resolver-field";

    /** The code of a {@code dataFetcherResultFields} entry that selects no field of the schema, so it matches no contract method and no model property. A warning. */
    public static final String UNUSED_DATA_FETCHER_RESULT_FIELD = "unused-data-fetcher-result-field";

    /** The code of a {@code directiveAnnotations} placeholder that names no argument of the directive where the schema applies it. An error. */
    public static final String UNKNOWN_ANNOTATION_PLACEHOLDER = "unknown-annotation-placeholder";

    /** The code of a {@code directiveAnnotations} entry whose directive no annotated element of the schema applies. A warning. */
    public static final String UNUSED_DIRECTIVE_ANNOTATION = "unused-directive-annotation";

    /**
     * The code of a {@code directiveAnnotations} entry that maps a directive to a security annotation (Micronaut Security {@code Secured},
     * or a Jakarta or javax {@code RolesAllowed}, {@code PermitAll} or {@code DenyAll}) where the schema applies the directive to an input
     * field. Nothing checks the annotation when the input is bound, so the field is not guarded. A warning.
     */
    public static final String UNENFORCED_INPUT_GUARD = "unenforced-input-guard";

    /**
     * The code of a {@code directiveAnnotations} entry that maps a directive to a security annotation (Micronaut Security {@code Secured},
     * or a Jakarta or javax {@code RolesAllowed}, {@code PermitAll} or {@code DenyAll}) where the schema applies the directive to an object
     * type. The annotation goes on the generated class only, so the fields of the type are not guarded. A warning.
     */
    public static final String UNENFORCED_TYPE_GUARD = "unenforced-type-guard";

    /** The code of an input type with more fields than the constructor of a record, a Kotlin data class or a Groovy class can take. An error. */
    public static final String INPUT_TOO_WIDE = "input-too-wide";

    /** The code of an object type whose generated model constructor exceeds the JVM parameter-slot limit. An error. */
    public static final String MODEL_TOO_WIDE = "model-too-wide";

    /** The code of a {@code typeMappings} entry {@code Type.field} for a field whose type is not a scalar. An error. */
    public static final String FIELD_MAPPING_NOT_SCALAR = "field-mapping-not-scalar";

    /** The code of a custom scalar in mode {@code CLIENT} whose class does not support the wire form that {@code scalarWireForms} names. An error. */
    public static final String CLIENT_SCALAR_CONFLICT = "client-scalar-conflict";

    /** The code of a {@code scalarWireForms} entry that names no custom scalar that the operations reach. A warning. */
    public static final String UNUSED_SCALAR_WIRE_FORM = "unused-scalar-wire-form";

    /** The code of a custom scalar in mode {@code CLIENT} that {@code unmappedScalars} OBJECT gives the class {@code Object}. A warning. */
    public static final String UNMAPPED_SCALAR_OBJECT = "unmapped-scalar-object";

    /** The code of a {@code scalarCodecs} class that is not a {@code ScalarCodec} or has no public constructor without parameters. An error. */
    public static final String INVALID_SCALAR_CODEC = "invalid-scalar-codec";

    /** The code of a union or interface that has a member that {@code typeMappings} maps to an external class. A warning. */
    public static final String MAPPED_MEMBER = "mapped-member";

    /** The code of a field of an interface that {@code typeMappings} maps to an external class, with a directive that {@code directiveAnnotations} maps to an annotation. A warning. */
    public static final String MAPPED_INTERFACE_DIRECTIVE = "mapped-interface-directive";

    /** The code of a Groovy model that gets two annotations of one mapped directive with different values on a getter, from its own field and the fields of its interfaces. An error. */
    public static final String CONFLICTING_DIRECTIVE_ANNOTATIONS = "conflicting-directive-annotations";

    /** The code of a union or interface whose member is a root operation type without a generated model. A warning. */
    public static final String ROOT_OPERATION_MEMBER = "root-operation-member";

    /** The code of a union that has a member that {@code interfaceTypes} generates as an interface. A warning. */
    public static final String SELECTED_MEMBER = "selected-member";

    /** The code of a field that implements an interface field of a list type with another element type. A warning. */
    public static final String NARROWED_LIST_FIELD = "narrowed-list-field";

    /** The code of an interface field incompatibility that prevents a generated type from implementing its accessors. An error. */
    public static final String INTERFACE_FIELD_CONFLICT = "interface-field-conflict";

    /** The code of a problem with the type mappings that a dependency carries. A warning. */
    public static final String DEPENDENCY_TYPE_MAPPINGS = "dependency-type-mappings";

    /** The code of an operation document that does not exist or cannot be read. */
    public static final String OPERATION_FILE_UNREADABLE = "operation-file-unreadable";

    /** The code of an operation document that is not valid GraphQL syntax. */
    public static final String OPERATION_SYNTAX_ERROR = "operation-syntax-error";

    /** The code of client mode without an operation: no document is given, none matches the options, or none defines an operation. */
    public static final String NO_OPERATION_DOCUMENTS = "no-operation-documents";

    /** The code of an operation name that two documents, or one document, define. */
    public static final String DUPLICATE_OPERATION = "duplicate-operation";

    /** The code of an operation without a name: the generated request class is named by the operation. */
    public static final String ANONYMOUS_OPERATION = "anonymous-operation";

    /** The code of a fragment name that two places define. */
    public static final String DUPLICATE_FRAGMENT = "duplicate-fragment";

    /** The code of an operation whose assembled document the schema does not accept, or whose fragment is defined nowhere. */
    public static final String OPERATION_INVALID = "operation-invalid";

    /** The code of a deprecated required input: an error, or a warning when the option {@code deprecatedRequiredInputs} is {@code ALLOW}. */
    public static final String DEPRECATED_REQUIRED_INPUT = "deprecated-required-input";

    /** The code of a schema that cannot be built for the validation of the operations. */
    public static final String CLIENT_SCHEMA_INVALID = "client-schema-invalid";

    /** The code of a field aliased to {@code __typename} in a document, which the injection of the type name reserves. */
    public static final String RESERVED_TYPENAME_ALIAS = "reserved-typename-alias";

    /** The code of an assembled document that is larger than a string constant of a class file can hold. */
    public static final String DOCUMENT_TOO_LARGE = "document-too-large";

    /** The code of a result model that cannot implement the interface of a fragment it spreads, so it does not. A warning. */
    public static final String FRAGMENT_INTERFACE_SKIPPED = "fragment-interface-skipped";

    /** The code of a subscription operation that the generated client interface leaves out, because the declarative client cannot run it. A warning. */
    public static final String SUBSCRIPTION_NOT_IN_INTERFACE = "subscription-not-in-interface";

    /** The code of an operation document whose directory has a segment that is not a Java package name, with {@code operationPackages} {@code SOURCE}. An error. */
    public static final String INVALID_OPERATION_PACKAGE = "invalid-operation-package";

    /**
     * Creates a diagnostic.
     */
    public Diagnostic {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
    }

    /**
     * Creates an error about an option.
     *
     * @param code       the code
     * @param optionName the name of the option
     * @param message    the message
     * @return the diagnostic
     */
    public static Diagnostic optionError(String code, String optionName, String message) {
        return new Diagnostic(Severity.ERROR, code, message, optionName, null);
    }

    /**
     * Promotes a warning to an error; the code, the message and the origin are kept.
     *
     * @return an error with the content of this warning, or this diagnostic when it is already an error
     */
    public Diagnostic promoted() {
        return isError() ? this : new Diagnostic(Severity.ERROR, code, message, optionName, origin);
    }

    /**
     * Whether this diagnostic stops the generation.
     *
     * @return {@code true} for an error
     */
    public boolean isError() {
        return severity == Severity.ERROR;
    }

    /**
     * How serious a diagnostic is.
     */
    public enum Severity {
        /** The generation does not produce files. */
        ERROR,
        /** The generation goes on. */
        WARNING
    }
}
