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
package io.micronaut.graphql.tools.client;

/**
 * The marker of the fallback member of an abstract selection that the code generator writes: the member that reads a type that the
 * selection does not name, which includes a type that the client does not know, such as one that the server added after the code was
 * generated. A type of the schema that no type condition of the selection names is read as this member as well, so the value says
 * that the selection has no member of its own for the type, and {@link #__typename()} tells which type it is. Only that member
 * implements the interface:
 *
 * <pre>{@code
 * switch (payload.error()) {
 *     case null -> log.info("No error");
 *     case SignInErrorSecurityError error -> retry(error.securityCode());
 *     case OtherType other -> log.warn("An error of the type {} has no member", other.__typename());
 * }
 * }</pre>
 *
 * <p>Every abstract selection reads the field {@code __typename}, so the record component of that name implements the accessor. A
 * pattern {@code switch} over the sealed interface of the selection stays exhaustive with a case for this type in place of the
 * fallback record, and the value of the selection is {@code null} where the field is nullable. Do not implement this interface in
 * application code.</p>
 *
 * @since 2.0.0
 */
public interface OtherType {

    /**
     * The name of the object type that the server sent.
     *
     * @return the value of the field {@code __typename} of the object
     */
    String __typename();
}
