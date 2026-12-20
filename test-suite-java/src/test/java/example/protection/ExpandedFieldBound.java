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
package example.protection;

import graphql.ExecutionInput;
import graphql.GraphqlErrorBuilder;
import graphql.execution.preparsed.PreparsedDocumentEntry;
import graphql.language.Document;
import graphql.language.Field;
import graphql.language.FragmentDefinition;
import graphql.language.FragmentSpread;
import graphql.language.InlineFragment;
import graphql.language.OperationDefinition;
import graphql.language.Selection;
import graphql.language.SelectionSet;
import io.micronaut.context.annotation.Requires;
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator;
import jakarta.inject.Singleton;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

// tag::bound[]
@Singleton
@Requires(env = ProtectionExtensionsFactory.ENVIRONMENT)
public class ExpandedFieldBound implements GraphQLDocumentProviderDecorator {

    private static final long MAX_EXPANDED_FIELDS = 10_000;
    private static final long SATURATED = 1L << 40;

    @Override
    public CompletableFuture<PreparsedDocumentEntry> getDocument(ExecutionInput input,
            Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>> next) {
        return next.apply(input).thenApply(entry -> !entry.hasErrors() && entry.getDocument() != null
                && expandedFields(entry.getDocument()) > MAX_EXPANDED_FIELDS
                ? new PreparsedDocumentEntry(GraphqlErrorBuilder.newError()
                        .message("the document expands to more than " + MAX_EXPANDED_FIELDS + " fields").build())
                : entry);
    }

    // the fields that the largest operation selects once every fragment spread is expanded, however often a fragment is reused
    private static long expandedFields(Document document) {
        Map<String, FragmentDefinition> fragments = new HashMap<>();
        document.getDefinitionsOfType(FragmentDefinition.class).forEach(fragment -> fragments.put(fragment.getName(), fragment));
        Map<String, Long> memo = new HashMap<>();
        long largest = 0;
        for (OperationDefinition operation : document.getDefinitionsOfType(OperationDefinition.class)) {
            largest = Math.max(largest, count(operation.getSelectionSet(), fragments, memo));
        }
        return largest;
    }

    private static long count(SelectionSet selections, Map<String, FragmentDefinition> fragments, Map<String, Long> memo) {
        long total = 0;
        for (Selection<?> selection : selections.getSelections()) {
            long fields;
            if (selection instanceof Field field) {
                fields = 1 + (field.getSelectionSet() == null ? 0 : count(field.getSelectionSet(), fragments, memo));
            } else if (selection instanceof InlineFragment inline) {
                fields = count(inline.getSelectionSet(), fragments, memo);
            } else {
                String name = ((FragmentSpread) selection).getName();
                Long known = memo.get(name);
                if (known == null) {
                    known = count(fragments.get(name).getSelectionSet(), fragments, memo);
                    memo.put(name, known);
                }
                fields = known;
            }
            total = Math.min(total + fields, SATURATED);
        }
        return total;
    }

}
// end::bound[]
