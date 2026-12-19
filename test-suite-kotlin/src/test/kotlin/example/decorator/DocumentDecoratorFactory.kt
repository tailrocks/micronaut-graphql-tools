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
package example.decorator

import graphql.ErrorClassification
import graphql.ErrorType
import graphql.GraphQLError
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.language.Field
import graphql.language.Node
import graphql.language.SourceLocation
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator
import jakarta.inject.Singleton

const val DOCUMENT_DECORATOR = "document-decorator"

@Factory
@Requires(env = [DOCUMENT_DECORATOR])
class DocumentDecoratorFactory {

    // tag::decorator[]
    @Singleton
    fun closedShelf(): GraphQLDocumentProviderDecorator =
        // runs on every execution, after the document cache: a cached document is judged again
        GraphQLDocumentProviderDecorator { input, next ->
            next.apply(input).thenApply { entry ->
                if (selectsAllBooks(entry)) {
                    PreparsedDocumentEntry(closed())
                } else {
                    entry
                }
            }
        }

    private fun selectsAllBooks(entry: PreparsedDocumentEntry): Boolean =
        entry.document?.let { selects(it, "allBooks") } ?: false

    // walks the whole document, so a field selected through a fragment is found too
    private fun selects(node: Node<*>, name: String): Boolean =
        (node is Field && node.name == name) || node.children.any { selects(it, name) }
    // end::decorator[]

}

// GraphqlErrorBuilder.newError() returns a recursive generic type that the Kotlin compiler cannot resolve against
// graphql-java 26 (StackOverflowError in compileTestKotlin), so the error that the builder would make is written out.
private fun closed(): GraphQLError = object : GraphQLError {
    override fun getMessage(): String = "the shelf is closed"

    override fun getLocations(): List<SourceLocation>? = null

    override fun getErrorType(): ErrorClassification = ErrorType.ValidationError
}
