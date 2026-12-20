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
package io.micronaut.graphql.tools.codegen.download;

import graphql.introspection.IntrospectionQueryBuilder;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Downloads the schema of a GraphQL endpoint as SDL. It posts the introspection query of graphql-java, fails on a status
 * other than 200, on GraphQL errors and on an answer that has no schema, and converts the result with graphql-java's
 * {@code IntrospectionResultToSchema} and {@code SchemaPrinter}. The SDL has every list sorted by name, so that a schema that did not
 * change gives the same bytes. Introspection does not carry the applications of custom directives, so the SDL has the directive
 * definitions and the {@code @deprecated} reasons, and no other directive application.
 */
public final class SchemaDownload {

    /**
     * The introspection query that is sent first: the schema with the descriptions and the deprecation of arguments and input fields.
     * A server that supports that deprecation leaves a deprecated argument or input field out of its answer unless the query asks for
     * it, and the SDL would lose a member that a client may still use. It leaves out the fields that only a newer server knows
     * ({@code isRepeatable}, {@code specifiedByURL}, {@code isOneOf}), and each would fail the query of a server that lacks it, which
     * would cost the deprecated members of that server as well.
     */
    private static final String QUERY = query(true);

    /**
     * The query that is sent again when a server rejects {@link #QUERY}: the same, without the arguments that the server does not know.
     * It is the query that servers of the 2018 specification answer.
     */
    private static final String COMPATIBLE_QUERY = query(false);

    private static final int MAX_ERRORS_SHOWN = 5;
    private static final int EXCERPT_LENGTH = 200;

    /**
     * The content types that a message names when the body is left out. The header is text of the server too, so any other value is
     * shown as {@code another content type}: a server could write a secret into it.
     */
    private static final Set<String> KNOWN_CONTENT_TYPES = Set.of("application/json", "application/graphql-response+json", "text/html",
            "text/plain", "application/xml", "text/xml", "application/problem+json");
    private static final int MAX_LINKS = 40;

    private SchemaDownload() {
    }

    private static String query(boolean inputValueDeprecation) {
        return IntrospectionQueryBuilder.build(IntrospectionQueryBuilder.Options.defaultOptions()
                .descriptions(true)
                .specifiedByUrl(false)
                .directiveIsRepeatable(false)
                .schemaDescription(false)
                .inputValueDeprecation(inputValueDeprecation)
                .isOneOf(false));
    }

    /**
     * Downloads the schema and returns it as SDL. A text of a server that goes into a message, the messages of the {@code errors} and
     * the excerpt of a body, is shown only when the request carries no secret, and first has the secrets of the request (the header
     * values, the query of the endpoint and each segment of its path of 8 or more characters) replaced by {@value Redaction#MASK}, because a
     * server can echo them. The endpoint is shown as its origin followed by {@code (path not shown)}. When the request
     * carries a secret (which includes a path segment of 8 or more characters), a message leaves the body of the answer out and names its status and content type instead, and leaves the
     * messages of the errors out and counts them, because no list of the encodings in which a server can echo a secret is complete.
     *
     * @param request the endpoint, the headers and the timeouts
     * @return the SDL, with a single line feed at the end
     * @throws SchemaDownloadException when the endpoint cannot be reached, answers with an error, or has no schema to give
     */
    static String fetch(SchemaDownloadRequest request) {
        String shown = SchemaDownloadRequest.display(request.endpoint());
        Redaction redaction = Redaction.of(request);
        Exchange.Response response = Exchange.post(request, "{\"query\":" + Json.quote(QUERY) + "}");
        Map<String, Object> body = body(response, shown, request);
        if (rejectsQuery(body)) {
            // a server that does not know the arguments for deprecated members: one more request, with the query of every server
            response = Exchange.post(request, "{\"query\":" + Json.quote(COMPATIBLE_QUERY) + "}");
            body = body(response, shown, request);
        }
        List<String> errors = errors(body);
        if (response.status() != 200) {
            throw new SchemaDownloadException("The GraphQL endpoint " + shown + " answered with HTTP status " + response.status()
                    + statusHint(response.status()) + errorsOf(errors, redaction) + (errors.isEmpty() ? bodyOf(response, redaction) : ""));
        }
        if (body == null) {
            throw new SchemaDownloadException("The answer of " + shown + " is not a JSON object. Check that the endpoint is a GraphQL"
                    + " endpoint that accepts a POST with a JSON body." + bodyOf(response, redaction));
        }
        if (!errors.isEmpty()) {
            throw new SchemaDownloadException("The GraphQL endpoint " + shown + " answered with errors" + introspectionHint(errors)
                    + errorsOf(errors, redaction));
        }
        if (!(body.get("data") instanceof Map<?, ?> data) || !(data.get("__schema") instanceof Map<?, ?>)) {
            throw new SchemaDownloadException("The answer of " + shown + " has no data.__schema. The server may have introspection"
                    + " disabled, or the endpoint is not a GraphQL endpoint.");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> schemaData = (Map<String, Object>) data;
        try {
            return IntrospectionSdl.toSdl(schemaData);
        } catch (IllegalArgumentException e) {
            // the message quotes names of the answer, which is text of the server: left out, as the body is, when the request carried
            // a secret
            throw new SchemaDownloadException("The introspection result of " + shown + " does not describe a valid schema"
                    + (redaction.hasSecrets() ? " (the details are omitted because the request carried credentials)"
                    : ": " + redaction.apply(e.getMessage())));
        }
    }

    /**
     * Downloads the schema and writes it to a file, but only when the content differs from what the file holds, so that an unchanged
     * schema leaves the file, and its modification time, alone. The file is replaced in one step, so a failure leaves the previous
     * content.
     *
     * @param request the endpoint, the headers and the timeouts
     * @param file    the file to write, whose directories are created
     * @return {@code true} when the file was written, {@code false} when it already held this schema
     * @throws SchemaDownloadException when the download fails, or the file cannot be written
     */
    public static boolean download(SchemaDownloadRequest request, Path file) {
        byte[] content = fetch(request).getBytes(StandardCharsets.UTF_8);
        Path shown = file.toAbsolutePath().normalize();
        Path target = shown;
        Path temporary = null;
        try {
            // a symbolic link is written through, so that it keeps pointing at the file that holds the schema
            target = resolve(target, 0);
            if (Files.isRegularFile(target) && Arrays.equals(Files.readAllBytes(target), content)) {
                return false;
            }
            Files.createDirectories(target.getParent());
            // beside the target, so that the move stays on one file store; created like any file that Files.write makes (the mode
            // that the umask allows), where Files.createTempFile would make it readable by the owner only
            temporary = target.resolveSibling("." + target.getFileName() + "." + UUID.randomUUID() + ".tmp");
            try (OutputStream out = Files.newOutputStream(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                out.write(content);
            }
            keepPermissions(target, temporary);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException e) {
            throw new SchemaDownloadException("Cannot write the schema to " + shown + ": " + e, e);
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException ignored) {
                    // the file is a temporary one; the failure that matters was thrown above
                }
            }
        }
    }

    /** The file that a path leads to when it is a symbolic link, also one whose target does not exist yet. */
    private static Path resolve(Path path, int depth) throws IOException {
        if (Files.exists(path)) {
            return path.toRealPath();
        }
        if (Files.isSymbolicLink(path)) {
            if (depth >= MAX_LINKS) {
                throw new IOException("too many levels of symbolic links at " + path);
            }
            return resolve(path.resolveSibling(Files.readSymbolicLink(path)).normalize(), depth + 1);
        }
        return path;
    }

    /** The replacement file gets the permissions of the file that it replaces, where the file system has permissions of that kind. */
    private static void keepPermissions(Path existing, Path replacement) throws IOException {
        if (Files.exists(existing)) {
            try {
                Files.setPosixFilePermissions(replacement, Files.getPosixFilePermissions(existing));
            } catch (UnsupportedOperationException notPosix) {
                // no permissions of that kind on this file system
            }
        }
    }

    /**
     * Whether the answer is the validation failure of a server that does not know an argument of the first query: GraphQL errors and
     * no data. A server may answer it with status 200 or 400, with the argument in the message ({@code includeDeprecated}), the
     * Apollo code {@code GRAPHQL_VALIDATION_FAILED} or a validation error of its own wording.
     */
    private static boolean rejectsQuery(Map<String, Object> body) {
        if (body == null || !(body.get("errors") instanceof List<?> errors) || errors.isEmpty()
                || (body.get("data") instanceof Map<?, ?> data && !data.isEmpty())) {
            return false;
        }
        for (Object error : errors) {
            if (!(error instanceof Map<?, ?> map)) {
                continue;
            }
            String message = map.get("message") instanceof String text ? text.toLowerCase(Locale.ROOT) : "";
            if (message.contains("includedeprecated") || message.contains("validation error") || message.contains("unknown argument")
                    || (map.get("extensions") instanceof Map<?, ?> extensions && "GRAPHQL_VALIDATION_FAILED".equals(extensions.get("code")))) {
                return true;
            }
        }
        return false;
    }

    /**
     * The body as a JSON object, or {@code null} when it is not one. A body that holds more values than {@link Json#maxValues(long)}
     * allows for the limit of the response fails
     * the download, with a message that has no part of the body: it is valid JSON, so the route of a body that is not JSON, which shows
     * an excerpt, is not the one to take.
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> body(Exchange.Response response, String shown, SchemaDownloadRequest request) {
        int maxValues = Json.maxValues(request.maxResponseBytes());
        try {
            return Json.parse(response.body(), maxValues) instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
        } catch (Json.TooManyValues e) {
            throw new SchemaDownloadException("The answer of " + shown + " (HTTP status " + response.status() + ") holds more than "
                    + maxValues + " JSON values (objects, arrays, strings, numbers and literals; one per " + Json.BYTES_PER_VALUE
                    + " bytes of maxResponseBytes), which is no schema, so the download stops.");
        } catch (Json.ParseException e) {
            return null;
        }
    }

    /** The messages of the {@code errors} member as the server wrote them, empty when it has none. A message is redacted where it is shown. */
    private static List<String> errors(Map<String, Object> body) {
        List<String> messages = new ArrayList<>();
        if (body != null && body.get("errors") instanceof List<?> errors) {
            for (Object error : errors) {
                if (error instanceof Map<?, ?> map && map.get("message") instanceof String message) {
                    messages.add(oneLine(message));
                } else {
                    messages.add("(an error without a message)");
                }
            }
        }
        return messages;
    }

    /**
     * The errors for a message: their texts, redacted, when the request carried no secret. With a secret only their number is shown,
     * because a server can write a secret in any encoding and no list of encodings is complete.
     */
    private static String errorsOf(List<String> errors, Redaction redaction) {
        String separator = "\n";
        if (errors.isEmpty()) {
            return "";
        }
        if (redaction.hasSecrets()) {
            return errors.size() == 1 ? ": 1 GraphQL error (its message is omitted because the request carried credentials)"
                    : ": " + errors.size() + " GraphQL errors (their messages are omitted because the request carried credentials)";
        }
        StringBuilder text = new StringBuilder(":");
        for (int i = 0; i < Math.min(errors.size(), MAX_ERRORS_SHOWN); i++) {
            text.append(separator).append("  - ").append(redaction.apply(errors.get(i)));
        }
        if (errors.size() > MAX_ERRORS_SHOWN) {
            text.append(separator).append("  - and ").append(errors.size() - MAX_ERRORS_SHOWN).append(" more");
        }
        return text.toString();
    }

    /** The hint is fixed text, chosen from the messages as the server wrote them: a masked word must not hide the hint. */
    private static String introspectionHint(List<String> errors) {
        boolean disabled = errors.stream().map(error -> error.toLowerCase(Locale.ROOT))
                .anyMatch(error -> error.contains("introspection") || error.contains("__schema"));
        return disabled ? " (the server seems to have introspection disabled, so its schema cannot be downloaded)" : "";
    }

    private static String statusHint(int status) {
        if (status >= 300 && status < 400) {
            return " (a redirect; redirects are not followed, so use the URL that the server redirects to)";
        }
        if (status == 401 || status == 403) {
            return " (the server refused the request; check the headers)";
        }
        return "";
    }

    /**
     * What a message shows of a body that has no GraphQL errors: the excerpt, redacted, when the request carried no secret. With a
     * secret the body is left out altogether: a server can write a secret in any encoding (HTML entities, a JSON string inside a
     * string, a charset of its own), and no list of encodings is complete, so the only text that is certain to hold none is none.
     */
    private static String bodyOf(Exchange.Response response, Redaction redaction) {
        if (!redaction.hasSecrets()) {
            return excerpt(redaction.applyToBody(response.body()));
        }
        String contentType = response.contentType().isEmpty() ? "no content type"
                : KNOWN_CONTENT_TYPES.contains(response.contentType()) ? "content type " + response.contentType() : "another content type";
        return " (" + contentType + "; the response body is omitted because the request carried credentials)";
    }

    private static String excerpt(String body) {
        String text = oneLine(body);
        if (text.isEmpty()) {
            return "";
        }
        return ": " + (text.length() > EXCERPT_LENGTH ? text.substring(0, EXCERPT_LENGTH) + "..." : text);
    }

    private static String oneLine(String text) {
        return text.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
    }
}
