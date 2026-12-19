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

import graphql.GraphqlErrorBuilder
import graphql.execution.preparsed.PreparsedDocumentEntry
import graphql.language.Field
import graphql.language.Node
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Requires
import io.micronaut.graphql.tools.customizer.GraphQLDocumentProviderDecorator
import jakarta.inject.Singleton

@Factory
@Requires(env = DocumentDecoratorFactory.ENVIRONMENT)
class DocumentDecoratorFactory {

    static final String ENVIRONMENT = 'document-decorator'

    // tag::decorator[]
    @Singleton
    GraphQLDocumentProviderDecorator closedShelf() {
        // runs on every execution, after the document cache: a cached document is judged again
        { input, next ->
            next.apply(input).thenApply { PreparsedDocumentEntry entry ->
                selectsAllBooks(entry)
                        ? new PreparsedDocumentEntry(GraphqlErrorBuilder.newError().message('the shelf is closed').build())
                        : entry
            }
        } as GraphQLDocumentProviderDecorator
    }

    private static boolean selectsAllBooks(PreparsedDocumentEntry entry) {
        entry.document != null && selects(entry.document, 'allBooks')
    }

    // walks the whole document, so a field selected through a fragment is found too
    private static boolean selects(Node node, String name) {
        (node instanceof Field && ((Field) node).name == name) || node.children.any { Node child -> selects(child, name) }
    }
    // end::decorator[]

}
