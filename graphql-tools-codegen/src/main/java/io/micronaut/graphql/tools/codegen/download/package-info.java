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
/**
 * Downloads the schema of a remote GraphQL server: it posts the standard introspection query to an endpoint, converts the result to
 * SDL with graphql-java and writes it to a file that the code generator reads like any other schema file. {@code SchemaDownload} is
 * the entry point, {@code SchemaDownloadRequest} holds and checks its settings, and {@code SchemaDownloadException} reports every
 * failure with a message that is safe to print: it never holds a header value of four or more characters, and it shows the endpoint
 * as its origin (scheme, host and port) followed by {@code (path not shown)}, never its path, query or fragment, because a capability
 * URL has a token in its path. A text of the server that echoes the path has its segments of eight or more characters replaced. When the request carries a secret (a
 * header value of four or more characters, a query, or a path segment of eight or more characters), a message holds no excerpt of the
 * body of the answer either, only its status and content type. The remaining types are package-private.
 *
 * <p><b>Audience.</b> Build-tool surface. Meant for the Gradle plugin and the Maven plugin; the Java types are build-tool internals,
 * not frozen for 1.0, and an application never has the package on its class path.</p>
 */
package io.micronaut.graphql.tools.codegen.download;
