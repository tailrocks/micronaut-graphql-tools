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
package io.micronaut.graphql.tools.internal;

import graphql.language.AstTransformer;
import graphql.language.Comment;
import graphql.language.Description;
import graphql.language.DescribedNode;
import graphql.language.DirectiveDefinition;
import graphql.language.EnumTypeDefinition;
import graphql.language.EnumTypeExtensionDefinition;
import graphql.language.EnumValueDefinition;
import graphql.language.FieldDefinition;
import graphql.language.InputObjectTypeDefinition;
import graphql.language.InputObjectTypeExtensionDefinition;
import graphql.language.InputValueDefinition;
import graphql.language.InterfaceTypeDefinition;
import graphql.language.InterfaceTypeExtensionDefinition;
import graphql.language.Node;
import graphql.language.NodeVisitorStub;
import graphql.language.ObjectTypeDefinition;
import graphql.language.ObjectTypeExtensionDefinition;
import graphql.language.SDLDefinition;
import graphql.language.ScalarTypeDefinition;
import graphql.language.SchemaDefinition;
import graphql.language.SchemaExtensionDefinition;
import graphql.language.TypeDefinition;
import graphql.language.UnionTypeDefinition;
import graphql.language.UnionTypeExtensionDefinition;
import graphql.schema.GraphQLSchema;
import graphql.schema.idl.RuntimeWiring;
import graphql.schema.idl.SchemaGenerator;
import graphql.schema.idl.TypeDefinitionRegistry;
import graphql.util.TraversalControl;
import graphql.util.TraverserContext;
import graphql.util.TreeTransformerUtil;
import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.config.CommentDescriptions;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Generates the executable schema with the policy for the {@code #} comment lines of the definitions, the value of
 * {@code micronaut.graphql.tools.schema.comment-descriptions}. The policy is applied once, before graphql-java builds the
 * schema, so a request pays nothing for it:
 * <ul>
 * <li>{@code raw} is graphql-java with its defaults, with no extra work.</li>
 * <li>{@code none} is graphql-java with {@code useCommentsAsDescriptions(false)}.</li>
 * <li>{@code trimmed} gives each definition without a {@code """} description the trimmed text of its comment lines as
 * its description, on a copy of the registry, and generates with {@code useCommentsAsDescriptions(false)}, so that
 * graphql-java never reads a comment itself. A comment that trims to nothing is no description.</li>
 * </ul>
 * A scalar is left out: graphql-java takes the description of a custom scalar from the scalar that the wiring provides,
 * never from its definition.
 */
@Internal
final class SchemaDescriptions {

    private static final NodeVisitorStub TRIM = new Trimming();

    private SchemaDescriptions() {
    }

    static GraphQLSchema generate(TypeDefinitionRegistry registry, RuntimeWiring wiring, CommentDescriptions mode) {
        SchemaGenerator generator = new SchemaGenerator();
        return switch (mode) {
            case RAW -> generator.makeExecutableSchema(registry, wiring);
            case NONE -> generator.makeExecutableSchema(withoutComments(), registry, wiring);
            case TRIMMED -> generator.makeExecutableSchema(withoutComments(), trimmed(registry), wiring);
        };
    }

    private static SchemaGenerator.Options withoutComments() {
        return SchemaGenerator.Options.defaultOptions().useCommentsAsDescriptions(false);
    }

    private static TypeDefinitionRegistry trimmed(TypeDefinitionRegistry registry) {
        AstTransformer transformer = new AstTransformer();
        TypeDefinitionRegistry result = new TypeDefinitionRegistry();
        for (SDLDefinition<?> definition : definitions(registry)) {
            // a new registry holds the standard scalars; the source's own definition of one (it may carry directives) wins
            if (definition instanceof ScalarTypeDefinition scalar && result.scalars().containsKey(scalar.getName())) {
                result.remove(result.scalars().get(scalar.getName()));
            }
            result.add((SDLDefinition<?>) transformer.transform(definition, TRIM)).ifPresent(error -> {
                throw new IllegalStateException("Cannot copy the schema definitions: " + error.getMessage());
            });
        }
        return result;
    }

    private static List<SDLDefinition<?>> definitions(TypeDefinitionRegistry registry) {
        List<SDLDefinition<?>> all = new ArrayList<>();
        registry.schemaDefinition().ifPresent(all::add);
        all.addAll(registry.getSchemaExtensionDefinitions());
        all.addAll(registry.getDirectiveDefinitions().values());
        all.addAll(registry.scalars().values());
        for (TypeDefinition<?> type : registry.types().values()) {
            all.add(type);
        }
        registry.scalarTypeExtensions().values().forEach(all::addAll);
        registry.objectTypeExtensions().values().forEach(all::addAll);
        registry.interfaceTypeExtensions().values().forEach(all::addAll);
        registry.unionTypeExtensions().values().forEach(all::addAll);
        registry.enumTypeExtensions().values().forEach(all::addAll);
        registry.inputObjectTypeExtensions().values().forEach(all::addAll);
        return all;
    }

    /**
     * The text that graphql-java-tools serves for the comment lines: a line that starts with {@code #} (a {@code ##} line
     * in the source) is dropped, the spaces at the end of each line are removed, then the indentation that the non-blank
     * lines share is removed, and one blank first line and one blank last line are removed, as Kotlin's
     * {@code trimIndent} does. Blank lines in between stay as empty lines.
     *
     * @param comments the comments of a node, the text after each {@code #}
     * @return the text, or {@code null} when no line has text
     */
    static String trim(List<Comment> comments) {
        List<String> lines = new ArrayList<>(comments.size());
        int indent = Integer.MAX_VALUE;
        for (Comment comment : comments) {
            String line = comment.getContent();
            if (line.startsWith("#")) {
                continue;
            }
            line = stripTrailing(line);
            if (!line.isEmpty()) {
                indent = Math.min(indent, indentation(line));
            }
            lines.add(line);
        }
        if (indent == Integer.MAX_VALUE) {
            return null;
        }
        int from = lines.get(0).isEmpty() ? 1 : 0;
        int to = lines.get(lines.size() - 1).isEmpty() ? lines.size() - 1 : lines.size();
        StringBuilder text = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) {
                text.append('\n');
            }
            String line = lines.get(i);
            text.append(line.isEmpty() ? line : line.substring(indent));
        }
        return text.toString();
    }

    private static int indentation(String line) {
        int i = 0;
        while (isWhitespace(line.charAt(i))) {
            i++;
        }
        return i;
    }

    private static String stripTrailing(String line) {
        int end = line.length();
        while (end > 0 && isWhitespace(line.charAt(end - 1))) {
            end--;
        }
        return line.substring(0, end);
    }

    /**
     * Whitespace as Kotlin's {@code Char.isWhitespace} defines it, which graphql-java-tools uses: Java whitespace plus
     * the space characters, such as the no-break space.
     */
    private static boolean isWhitespace(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    /**
     * Gives a definition that has comments and no description the trimmed comments as its description. The comment of a
     * type extension is no description of anything, so an extension keeps its own description and only its members change.
     */
    private static final class Trimming extends NodeVisitorStub {

        @Override
        public TraversalControl visitSchemaDefinition(SchemaDefinition node, TraverserContext<Node> context) {
            return node instanceof SchemaExtensionDefinition ? TraversalControl.CONTINUE
                    : describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitDirectiveDefinition(DirectiveDefinition node, TraverserContext<Node> context) {
            return describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitObjectTypeDefinition(ObjectTypeDefinition node, TraverserContext<Node> context) {
            return node instanceof ObjectTypeExtensionDefinition ? TraversalControl.CONTINUE
                    : describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitInterfaceTypeDefinition(InterfaceTypeDefinition node, TraverserContext<Node> context) {
            return node instanceof InterfaceTypeExtensionDefinition ? TraversalControl.CONTINUE
                    : describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitUnionTypeDefinition(UnionTypeDefinition node, TraverserContext<Node> context) {
            return node instanceof UnionTypeExtensionDefinition ? TraversalControl.CONTINUE
                    : describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitEnumTypeDefinition(EnumTypeDefinition node, TraverserContext<Node> context) {
            return node instanceof EnumTypeExtensionDefinition ? TraversalControl.CONTINUE
                    : describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitInputObjectTypeDefinition(InputObjectTypeDefinition node, TraverserContext<Node> context) {
            return node instanceof InputObjectTypeExtensionDefinition ? TraversalControl.CONTINUE
                    : describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitFieldDefinition(FieldDefinition node, TraverserContext<Node> context) {
            return describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitInputValueDefinition(InputValueDefinition node, TraverserContext<Node> context) {
            return describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        @Override
        public TraversalControl visitEnumValueDefinition(EnumValueDefinition node, TraverserContext<Node> context) {
            return describe(node, context, description -> node.transform(builder -> builder.description(description)));
        }

        private static TraversalControl describe(DescribedNode<?> node, TraverserContext<Node> context,
                                                 Function<Description, Node> withDescription) {
            if (node.getDescription() != null || node.getComments().isEmpty()) {
                return TraversalControl.CONTINUE;
            }
            String text = trim(node.getComments());
            if (text == null) {
                return TraversalControl.CONTINUE;
            }
            return TreeTransformerUtil.changeNode(context,
                    withDescription.apply(new Description(text, null, text.indexOf('\n') >= 0)));
        }

    }

}
