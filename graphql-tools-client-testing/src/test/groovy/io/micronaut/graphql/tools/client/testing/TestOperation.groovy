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
package io.micronaut.graphql.tools.client.testing

import io.micronaut.core.annotation.Nullable
import io.micronaut.core.type.Argument
import io.micronaut.graphql.tools.client.OperationDescriptor
import io.micronaut.graphql.tools.client.OperationType

/** An operation descriptor for the specs: a name, a document, variables as a map and a result type, as the generator writes one. */
class TestOperation<R> implements OperationDescriptor<Map<String, Object>, R> {

    final String name
    final String document
    final Map<String, Object> variables
    final Argument<R> resultType
    final String rootField

    TestOperation(String name, Map<String, Object> variables = [:], Argument<R> resultType = (Argument<R>) Argument.mapOf(String, Object),
                  String rootField = 'order') {
        this.name = name
        this.document = "query ${name}(\$id: ID) { order(id: \$id) { id } }".toString()
        this.variables = variables
        this.resultType = resultType
        this.rootField = rootField
    }

    @Override String getName() { name }
    @Override OperationType getKind() { OperationType.QUERY }
    @Override String getDocument() { document }
    @Override String getHash() { '0' * 64 }
    @Override Map<String, Object> getVariables() { variables }
    @Override Argument<R> getResultType() { resultType }
    @Override @Nullable String getRootField() { rootField }
}
