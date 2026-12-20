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
package example.protection

import graphql.ErrorClassification
import graphql.ErrorType
import graphql.ExecutionInput
import graphql.GraphQLError
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.language.Document
import graphql.language.Field
import graphql.language.FragmentDefinition
import graphql.language.FragmentSpread
import graphql.language.InlineFragment
import graphql.language.OperationDefinition
import graphql.language.SelectionSet
import graphql.language.SourceLocation
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator
import jakarta.inject.Singleton
import java.util.concurrent.CompletableFuture
import java.util.function.Function

// tag::bound[]
@Singleton
@Requires(env = [PROTECTION_EXTENSIONS])
class ExpandedFieldBound : GraphQLDocumentProviderDecorator {

    override fun getDocument(
        input: ExecutionInput,
        next: Function<ExecutionInput, CompletableFuture<PreparsedDocumentEntry>>
    ): CompletableFuture<PreparsedDocumentEntry> = next.apply(input).thenApply { entry ->
        val document = entry.document
        if (!entry.hasErrors() && document != null && expandedFields(document) > MAX_EXPANDED_FIELDS) {
            PreparsedDocumentEntry(tooLarge())
        } else {
            entry
        }
    }

    // the fields that the largest operation selects once every fragment spread is expanded, however often a fragment is reused
    private fun expandedFields(document: Document): Long {
        val fragments = document.getDefinitionsOfType(FragmentDefinition::class.java).associateBy { it.name }
        val memo = HashMap<String, Long>()
        return document.getDefinitionsOfType(OperationDefinition::class.java)
            .maxOfOrNull { count(it.selectionSet, fragments, memo) } ?: 0L
    }

    private fun count(selections: SelectionSet, fragments: Map<String, FragmentDefinition>, memo: MutableMap<String, Long>): Long {
        var total = 0L
        for (selection in selections.selections) {
            val fields = when (selection) {
                is Field -> 1 + (selection.selectionSet?.let { count(it, fragments, memo) } ?: 0L)
                is InlineFragment -> count(selection.selectionSet, fragments, memo)
                is FragmentSpread -> memo.getOrPut(selection.name) { count(fragments.getValue(selection.name).selectionSet, fragments, memo) }
                else -> 0L
            }
            total = minOf(total + fields, SATURATED)
        }
        return total
    }

    private companion object {
        const val MAX_EXPANDED_FIELDS = 10_000L
        const val SATURATED = 1L shl 40
    }

}

// GraphqlErrorBuilder.newError() returns a recursive generic type that the Kotlin compiler cannot resolve against
// graphql-java 26 (StackOverflowError in compileTestKotlin), so the error that the builder would make is written out.
private fun tooLarge(): GraphQLError = object : GraphQLError {
    override fun getMessage(): String = "the document expands to more than 10000 fields"

    override fun getLocations(): List<SourceLocation>? = null

    override fun getErrorType(): ErrorClassification = ErrorType.ValidationError
}
// end::bound[]
