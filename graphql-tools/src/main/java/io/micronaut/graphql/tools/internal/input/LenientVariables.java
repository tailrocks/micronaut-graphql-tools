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
package io.micronaut.graphql.tools.internal.input;

import graphql.ExecutionInput;
import graphql.execution.preparsed.PreparsedDocumentEntry;
import graphql.execution.preparsed.PreparsedDocumentProvider;
import graphql.language.AstPrinter;
import graphql.language.Document;
import graphql.language.ListType;
import graphql.language.NonNullType;
import graphql.language.OperationDefinition;
import graphql.language.Type;
import graphql.language.TypeName;
import graphql.language.VariableDefinition;
import graphql.schema.GraphQLInputObjectField;
import graphql.schema.GraphQLInputObjectType;
import graphql.schema.GraphQLList;
import graphql.schema.GraphQLNonNull;
import graphql.schema.GraphQLScalarType;
import graphql.schema.GraphQLSchema;
import graphql.schema.GraphQLType;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * {@code execution.lenient-variables}: a value of a variable that has another JSON type than its {@code Int}, {@code Float},
 * {@code Boolean} or {@code String} is read as one before graphql-java coerces the variables. The declared types come from the
 * document that the delegate parsed or took from its cache. Only a request in which a value has to change goes through
 * parsing and validation again, with the read values; the schema, literals in the document and answers are not touched. A
 * value that cannot be read stays as it came, and graphql-java refuses it.
 */
@Internal
public final class LenientVariables implements PreparsedDocumentProvider {

    // parsing a number costs more than linear in its length, and a client chooses the length
    private static final int MAX_NUMBER = 100;

    private final @Nullable PreparsedDocumentProvider delegate;
    private final GraphQLSchema schema;

    /**
     * @param delegate parses or takes from its cache, and checks, the document whose variable types are read
     * @param schema   the schema of the types
     */
    public LenientVariables(@Nullable PreparsedDocumentProvider delegate, GraphQLSchema schema) {
        this.delegate = delegate;
        this.schema = schema;
    }

    @Override
    public CompletableFuture<PreparsedDocumentEntry> getDocumentAsync(ExecutionInput input,
                                                                      Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        CompletableFuture<PreparsedDocumentEntry> parsed = delegate == null
                ? CompletableFuture.completedFuture(parseAndValidate.apply(input))
                : delegate.getDocumentAsync(input, parseAndValidate);
        return input.getVariables().isEmpty() ? parsed : parsed.thenApply(entry -> read(entry, input, parseAndValidate));
    }

    /**
     * Present on graphql-java lines that declare it abstract; later lines dropped it.
     *
     * @param input            the input
     * @param parseAndValidate parses and validates the query
     * @return the entry
     */
    public PreparsedDocumentEntry getDocument(ExecutionInput input, Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        return getDocumentAsync(input, parseAndValidate).join();
    }

    private PreparsedDocumentEntry read(PreparsedDocumentEntry entry, ExecutionInput input,
                                        Function<ExecutionInput, PreparsedDocumentEntry> parseAndValidate) {
        Document document = entry.getDocument();
        if (document == null || entry.hasErrors()) {
            return entry;
        }
        Map<String, Object> changed = null;
        for (OperationDefinition operation : document.getDefinitionsOfType(OperationDefinition.class)) {
            String name = input.getOperationName();
            if (name != null && !name.isEmpty() && !name.equals(operation.getName())) {
                continue;
            }
            for (VariableDefinition variable : operation.getVariableDefinitions()) {
                Object value = input.getVariables().get(variable.getName());
                Object read = read(typeOf(variable.getType()), value);
                if (read != value) {
                    if (changed == null) {
                        changed = new LinkedHashMap<>(input.getVariables());
                    }
                    changed.put(variable.getName(), read);
                }
            }
            break;
        }
        if (changed == null) {
            return entry;
        }
        Map<String, Object> variables = changed;
        // parseAndValidate hands graphql-java the input that it executes. The text of the request is kept where it is that of
        // the resolved document, so that errors name its lines; a provider may have resolved a name or a hash instead
        String resolved = AstPrinter.printAstCompact(document);
        if (!input.getQuery().isEmpty()) {
            PreparsedDocumentEntry sent = parseAndValidate.apply(input.transform(builder -> builder.variables(variables)));
            if (!sent.hasErrors() && AstPrinter.printAstCompact(sent.getDocument()).equals(resolved)) {
                return sent;
            }
        }
        return parseAndValidate.apply(input.transform(builder -> builder.query(resolved).variables(variables)));
    }

    private @Nullable GraphQLType typeOf(Type<?> type) {
        if (type instanceof NonNullType nonNull) {
            return typeOf(nonNull.getType());
        }
        if (type instanceof ListType list) {
            GraphQLType of = typeOf(list.getType());
            return of == null ? null : GraphQLList.list(of);
        }
        return schema.getType(((TypeName) type).getName());
    }

    /** @return the value read as the type says; the very same object when nothing in it changes */
    private static @Nullable Object read(@Nullable GraphQLType type, @Nullable Object value) {
        if (type == null || value == null) {
            return value;
        }
        if (type instanceof GraphQLNonNull nonNull) {
            return read(nonNull.getWrappedType(), value);
        }
        if (type instanceof GraphQLList list) {
            if (!(value instanceof List<?> items)) {
                return read(list.getWrappedType(), value);
            }
            List<Object> changed = null;
            for (int i = 0; i < items.size(); i++) {
                Object read = read(list.getWrappedType(), items.get(i));
                if (read != items.get(i)) {
                    if (changed == null) {
                        changed = new ArrayList<>(items);
                    }
                    changed.set(i, read);
                }
            }
            return changed == null ? value : changed;
        }
        if (type instanceof GraphQLScalarType scalar) {
            return scalar(scalar.getName(), value);
        }
        if (type instanceof GraphQLInputObjectType object && value instanceof Map<?, ?> fields) {
            Map<Object, Object> changed = null;
            for (Map.Entry<?, ?> entry : fields.entrySet()) {
                GraphQLInputObjectField field = entry.getKey() instanceof String name ? object.getField(name) : null;
                if (field == null) {
                    continue;
                }
                Object read = read(field.getType(), entry.getValue());
                if (read != entry.getValue()) {
                    if (changed == null) {
                        changed = new LinkedHashMap<>(fields);
                    }
                    changed.put(entry.getKey(), read);
                }
            }
            return changed == null ? value : changed;
        }
        return value;
    }

    private static Object scalar(String name, Object value) {
        try {
            return switch (name) {
                // a whole number only: "5", "5.0" and "1e2", not "5.5" or " 5 "
                case "Int" -> value instanceof String text && text.length() <= MAX_NUMBER ? new BigDecimal(text).intValueExact() : value;
                case "Float" -> value instanceof String text && text.length() <= MAX_NUMBER ? new BigDecimal(text).doubleValue() : value;
                case "Boolean" -> flag(value);
                case "String" -> value instanceof String ? value : String.valueOf(value);
                default -> value;
            };
        } catch (ArithmeticException | NumberFormatException e) {
            return value;
        }
    }

    private static Object flag(Object value) {
        if (value instanceof String text && (text.equalsIgnoreCase("true") || text.equalsIgnoreCase("false"))) {
            return Boolean.parseBoolean(text);
        }
        return value instanceof Number number ? number.doubleValue() != 0 : value;
    }
}
