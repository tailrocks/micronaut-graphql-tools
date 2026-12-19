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
package io.micronaut.graphql.tools.internal.http;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.Nullable;
import io.micronaut.serde.annotation.Serdeable;

import java.util.Map;

/**
 * The members of a GraphQL-over-HTTP request that the library reads from a JSON body: the three of the transport's own request body
 * and the {@code extensions} that it lacks. It is a bean with a no-argument constructor and accessors, as that type is, so Micronaut
 * Serialization reads it through its compile-time introspection and Jackson databind reads it without annotations. Other members are
 * ignored, and a member of the wrong JSON type fails the read, which the controller answers with {@code 400}.
 *
 * <p>Jackson 3 databind reads a bean by reflection, so the {@code reflect-config.json} of this jar registers the class for a native
 * image, as {@code micronaut-graphql} registers its own request body. Rename or move it together with that entry; {@code NativeReflectConfigSpec}
 * checks that they agree.</p>
 */
@Internal
@Serdeable
public final class LibraryGraphQLRequestBody {

    private String query;
    private String operationName;
    private Map<String, Object> variables;
    private Map<String, Object> extensions;

    /**
     * @return the document
     */
    @Nullable
    public String getQuery() {
        return query;
    }

    /**
     * @param query the document
     */
    public void setQuery(@Nullable String query) {
        this.query = query;
    }

    /**
     * @return the name of the operation to run
     */
    @Nullable
    public String getOperationName() {
        return operationName;
    }

    /**
     * @param operationName the name of the operation to run
     */
    public void setOperationName(@Nullable String operationName) {
        this.operationName = operationName;
    }

    /**
     * @return the variables
     */
    @Nullable
    public Map<String, Object> getVariables() {
        return variables;
    }

    /**
     * @param variables the variables
     */
    public void setVariables(@Nullable Map<String, Object> variables) {
        this.variables = variables;
    }

    /**
     * @return the request extensions
     */
    @Nullable
    public Map<String, Object> getExtensions() {
        return extensions;
    }

    /**
     * @param extensions the request extensions
     */
    public void setExtensions(@Nullable Map<String, Object> extensions) {
        this.extensions = extensions;
    }

}
