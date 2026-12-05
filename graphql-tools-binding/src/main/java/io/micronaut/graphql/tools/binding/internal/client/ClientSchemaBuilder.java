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
package io.micronaut.graphql.tools.binding.internal.client;

import graphql.GraphQLError;
import graphql.GraphqlErrorBuilder;
import graphql.language.AstTransformer;
import graphql.language.InputValueDefinition;
import graphql.language.NamedNode;
import graphql.language.Node;
import graphql.language.NodeVisitorStub;
import graphql.language.NonNullType;
import graphql.language.SDLDefinition;
import graphql.language.SourceLocation;
import graphql.schema.GraphQLSchema;
import graphql.util.TraversalControl;
import graphql.util.TraverserContext;
import graphql.util.TreeTransformerUtil;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.schema.idl.UnExecutableSchemaGenerator;
import graphql.schema.idl.errors.SchemaProblem;
import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.binding.BindingCode;
import io.micronaut.graphql.tools.binding.internal.finding.Finding;
import io.micronaut.graphql.tools.binding.internal.finding.SchemaLocation;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSourceException;
import io.micronaut.graphql.tools.binding.internal.schema.SchemaSources;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

/**
 * Builds the schema that a client document is validated against. graphql-java builds a schema recursively through the type
 * references, so a long chain of types (about 1,300 on a default compiler thread) overflows the stack; the build therefore
 * runs on a thread of its own with a large stack, and a stack that is still too small is a finding, not a crash of the
 * compiler.
 */
@Internal
public final class ClientSchemaBuilder {

    /** The stack of the thread that builds a schema: memory is committed as the build uses it. */
    public static final long STACK_BYTES = 512L * 1024 * 1024;

    private static final String THREAD = "graphql-tools-client-schema";

    private ClientSchemaBuilder() {
    }

    /**
     * @param name       the schema name
     * @param sources    the {@code *.graphqls} sources of the schema
     * @param stackBytes the stack of the thread that builds it
     * @return the schema, or a {@code client-schema-invalid} finding
     */
    public static Built build(String name, List<SchemaSources.Source> sources, long stackBytes) {
        return build(name, sources, stackBytes, false);
    }

    /**
     * @param name                    the schema name
     * @param sources                 the {@code *.graphqls} sources of the schema
     * @param stackBytes              the stack of the thread that builds it
     * @param allowDeprecatedRequired whether a deprecated required input field or argument passes, with a warning, instead of
     *                                failing the build of the schema
     * @return the schema, or a {@code client-schema-invalid} finding
     */
    public static Built build(String name, List<SchemaSources.Source> sources, long stackBytes, boolean allowDeprecatedRequired) {
        AtomicReference<GraphQLSchema> schema = new AtomicReference<>();
        List<String> warnings = new ArrayList<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Runnable task = () -> {
            try {
                schema.set(read(sources, allowDeprecatedRequired, warnings));
            } catch (Throwable e) {
                failure.set(e);
            }
        };
        Thread worker = new Thread(null, task, THREAD, stackBytes);
        worker.setDaemon(true);
        try {
            worker.start();
            worker.join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Built(null, invalid(name, "the build of the schema was interrupted", null, null), List.of());
        } catch (OutOfMemoryError e) {
            // the system gave no thread with that stack (a limit on memory or on threads): build here, where an overflow is a finding too
            task.run();
        }
        Throwable thrown = failure.get();
        if (thrown == null) {
            return new Built(schema.get(), null, List.copyOf(warnings));
        }
        if (thrown instanceof StackOverflowError) {
            return new Built(null, invalid(name, "the schema has a chain of type references that is too long to build (the build "
                    + "ran out of stack)", "shorten the chain of type references, or compile with "
                    + "micronaut.graphql.tools.processor.client.checks=false", null), List.of());
        }
        if (thrown instanceof SchemaProblem problem) {
            return new Built(null, invalid(name, problem.getErrors().stream().map(GraphQLError::getMessage)
                    .collect(Collectors.joining("; ")), null, location(problem)), List.of());
        }
        if (thrown instanceof SchemaSourceException) {
            return new Built(null, invalid(name, thrown.getMessage(), null, null), List.of());
        }
        if (thrown instanceof RuntimeException exception) {
            return new Built(null, invalid(name, "the schema cannot be built: " + exception, null, null), List.of());
        }
        if (thrown instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException(thrown);
    }

    /**
     * @param directories the directories of the {@code *.graphqls} files
     * @return the sources, named by absolute path
     */
    public static List<SchemaSources.Source> sources(List<Path> directories) {
        return SchemaSources.readDirectories(directories).stream()
                .map(it -> new SchemaSources.Source(directories.size() > 1 ? Path.of(it.name()).toAbsolutePath().toString()
                        : directories.get(0).resolve(it.name()).toAbsolutePath().toString(), it.text()))
                .toList();
    }

    private static GraphQLSchema read(List<SchemaSources.Source> sources, boolean allowDeprecatedRequired, List<String> warnings) {
        SchemaSources.Loaded loaded = SchemaSources.load(sources);
        if (loaded.read().isEmpty()) {
            throw new SchemaSourceException("no schema definition in " + sources.stream().map(SchemaSources.Source::name).toList()
                    + ": every file is empty or holds only operations");
        }
        List<String> deprecated = new ArrayList<>();
        List<GraphQLError> errors = new ArrayList<>();
        TypeDefinitionRegistry registry = allowing(loaded.registry(), allowDeprecatedRequired, deprecated, errors);
        if (!errors.isEmpty()) {
            throw new SchemaProblem(errors);
        }
        warnings.addAll(deprecated);
        return UnExecutableSchemaGenerator.makeUnExecutableSchema(registry);
    }

    // graphql-java rejects a required input that is deprecated on some versions only, so the walk is ours: each one is an error, or
    // with the option a warning, and the copy that graphql-java checks has the directive removed, the same way the code generator does
    private static TypeDefinitionRegistry allowing(TypeDefinitionRegistry source, boolean allow, List<String> warnings,
                                                   List<GraphQLError> errors) {
        List<SDLDefinition<?>> definitions = new ArrayList<>();
        source.schemaDefinition().ifPresent(definitions::add);
        collect(definitions, source.types().values());
        collect(definitions, source.scalars().values());
        collect(definitions, source.getDirectiveDefinitions().values());
        collect(definitions, source.getSchemaExtensionDefinitions());
        source.objectTypeExtensions().values().forEach(list -> collect(definitions, list));
        source.interfaceTypeExtensions().values().forEach(list -> collect(definitions, list));
        source.unionTypeExtensions().values().forEach(list -> collect(definitions, list));
        source.enumTypeExtensions().values().forEach(list -> collect(definitions, list));
        source.inputObjectTypeExtensions().values().forEach(list -> collect(definitions, list));
        source.scalarTypeExtensions().values().forEach(list -> collect(definitions, list));
        TypeDefinitionRegistry copy = new TypeDefinitionRegistry();
        for (SDLDefinition<?> definition : definitions) {
            copy.add(withoutDeprecatedRequired(definition, allow, warnings, errors)).ifPresent(error -> {
                throw new SchemaProblem(List.of(error));
            });
        }
        return copy;
    }

    private static void collect(List<SDLDefinition<?>> into, java.util.Collection<?> definitions) {
        definitions.forEach(definition -> into.add((SDLDefinition<?>) definition));
    }

    private static SDLDefinition<?> withoutDeprecatedRequired(SDLDefinition<?> definition, boolean allow, List<String> warnings,
                                                              List<GraphQLError> errors) {
        return (SDLDefinition<?>) new AstTransformer().transform(definition, new NodeVisitorStub() {
            @Override
            public TraversalControl visitInputValueDefinition(InputValueDefinition input, TraverserContext<Node> context) {
                boolean required = input.getType() instanceof NonNullType && input.getDefaultValue() == null;
                if (!required || input.getDirectives("deprecated").isEmpty()) {
                    return TraversalControl.CONTINUE;
                }
                Node<?> parent = context.getParentNode();
                SourceLocation at = input.getSourceLocation();
                String name = (parent instanceof NamedNode<?> named ? named.getName() + "." : "") + input.getName();
                String where = at != null && at.getSourceName() != null ? " at " + at.getSourceName() + ":" + at.getLine() + ":"
                        + at.getColumn() : "";
                if (!allow) {
                    errors.add(GraphqlErrorBuilder.newError().message("the required input '" + name + "'" + where
                            + " is deprecated, and a required input cannot be deprecated").locations(at == null ? null : List.of(at)).build());
                    return TraversalControl.CONTINUE;
                }
                warnings.add("the required input '" + name + "'" + where + " is deprecated; it is allowed by "
                        + "micronaut.graphql.tools.processor.client.deprecated.required.inputs=allow");
                return TreeTransformerUtil.changeNode(context, input.transform(builder -> builder.directives(
                        input.getDirectives().stream().filter(directive -> !"deprecated".equals(directive.getName())).toList())));
            }
        });
    }

    // the position of the first problem that names its file
    private static @Nullable SchemaLocation location(SchemaProblem problem) {
        for (GraphQLError error : problem.getErrors()) {
            for (SourceLocation at : error.getLocations() == null ? List.<SourceLocation>of() : error.getLocations()) {
                if (at.getSourceName() != null) {
                    return new SchemaLocation(at.getSourceName(), at.getLine(), at.getColumn());
                }
            }
        }
        return null;
    }

    private static Finding invalid(String name, String sentence, @Nullable String fix, @Nullable SchemaLocation location) {
        return new Finding(BindingCode.CLIENT_SCHEMA_INVALID.getCode(), name, "the client schema " + name + " is not valid: "
                + sentence, null, null, location, fix == null ? "correct the schema file at the position that the message gives, or "
                + "compile with micronaut.graphql.tools.processor.client.checks=false" : fix);
    }

    /**
     * What a build produced.
     *
     * @param schema   the schema, null when it cannot be built
     * @param problem  why it cannot, null when it was built
     * @param warnings what the build allowed, one sentence each
     */
    public record Built(@Nullable GraphQLSchema schema, @Nullable Finding problem, List<String> warnings) {
    }
}
