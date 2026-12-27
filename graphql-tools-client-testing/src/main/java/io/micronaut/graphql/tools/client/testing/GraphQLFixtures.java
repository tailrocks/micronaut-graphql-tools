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
package io.micronaut.graphql.tools.client.testing;

import io.micronaut.core.annotation.Experimental;
import io.micronaut.graphql.tools.client.GraphQLResponse;
import io.micronaut.graphql.tools.client.OperationDescriptor;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.json.JsonMapper;
import org.jspecify.annotations.Nullable;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.jar.JarEntry;

/**
 * Recorded GraphQL responses as test fixtures: a text file on the class path that a test decodes through the
 * {@link OperationDescriptor} of an operation, to check the result type, or that the stub server sends as a reply, so that the code
 * under test reads the same text.
 *
 * <pre>{@code
 * SearchProfile.Result profiles = GraphQLFixtures.decodeData(operation, mapper, MyTest.class, "profiles.json");
 * server.on(RequestMatcher.operation("SearchProfile"))
 *         .thenReply(GraphQLFixtures.dataReply(operation, mapper, MyTest.class, "profiles.json"));
 * }</pre>
 *
 * <p>A fixture is read from the class path as UTF-8, next to an anchor class: the name is relative to the package of the anchor, as
 * {@link Class#getResourceAsStream(String)} reads it, and a name that starts with {@code /} is absolute. A name that is empty, that ends
 * with {@code /} or whose last segment is {@code .} or {@code ..} names no file, and neither does the name of a directory. A name that
 * names no file, a directory, a missing file and a file that is not valid UTF-8 throw {@link IllegalArgumentException} with the name that
 * was looked up. One UTF-8 byte order mark at the start of a fixture is skipped, because editors write one.</p>
 *
 * <p>A fixture holds either the JSON of the {@code data} member only, for {@link #decodeData} and {@link #dataReply}, or a whole
 * response with {@code data}, {@code errors} and {@code extensions}, for {@link #decodeResponse} and {@link #responseReply}. The
 * decoders read the fixture as the client reads a response and throw what the descriptor throws, a {@link GraphQLClientException} with
 * the code {@code decode-error} when the text does not fit the operation. Like the decoding of a response by the client,
 * {@link #decodeData} and {@link #decodeResponse} read the first JSON value and ignore any text after it. The reply methods decode the
 * fixture first, so that a fixture that does not fit the operation fails where the test builds the reply, with
 * {@link IllegalArgumentException} that names the fixture and the operation, and not as a decoding failure of the code under test. They
 * also refuse a fixture with text after the JSON value, such as a second value, because the reply would send it as a body that is not
 * JSON.</p>
 *
 * <p>The mapper is a parameter, for example the Micronaut Serialization mapper of the test; the kit keeps none.</p>
 */
@Experimental
public final class GraphQLFixtures {

    // U+FEFF as the first character of a text that was decoded from UTF-8
    private static final char BYTE_ORDER_MARK = 0xFEFF;

    private GraphQLFixtures() {
    }

    /**
     * Reads a fixture as text. One UTF-8 byte order mark at the start is skipped.
     *
     * @param anchor the class that the name is relative to
     * @param name   the name of the resource: relative to the package of the anchor, or absolute with a leading {@code /}
     * @return the text
     * @throws IllegalArgumentException when the name is empty, ends with {@code /} or has {@code .} or {@code ..} as its last segment, or
     *                                  the resource is missing, is a directory or is not valid UTF-8
     * @throws UncheckedIOException     when the resource cannot be read
     * @throws NullPointerException     when an argument is {@code null}
     */
    public static String resource(Class<?> anchor, String name) {
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.endsWith("/")) {
            throw new IllegalArgumentException("the fixture name \"" + name + "\" does not name a file");
        }
        if (isDotSegment(name.substring(name.lastIndexOf('/') + 1))) {
            throw new IllegalArgumentException("the fixture name \"" + name + "\" does not name a file: it is a directory");
        }
        String path = path(anchor, name);
        URL url = anchor.getResource(name);
        if (url == null) {
            throw missing(anchor, path);
        }
        byte[] bytes;
        try {
            if (isDirectory(url)) {
                throw new IllegalArgumentException("the fixture \"" + path + "\" is a directory, not a file (looked up next to "
                        + anchor.getName() + ")");
            }
            try (InputStream in = url.openStream()) {
                bytes = in.readAllBytes();
            }
        } catch (FileNotFoundException e) {
            // an entry that a jar has only as the prefix of others: the class loader may list it, and the jar has no entry to read
            throw missing(anchor, path);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read the fixture \"" + path + "\"", e);
        }
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
            return !text.isEmpty() && text.charAt(0) == BYTE_ORDER_MARK ? text.substring(1) : text;
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("the fixture \"" + path + "\" is not valid UTF-8", e);
        }
    }

    private static boolean isDotSegment(String segment) {
        return segment.equals(".") || segment.equals("..");
    }

    private static IllegalArgumentException missing(Class<?> anchor, String path) {
        return new IllegalArgumentException("the fixture \"" + path + "\" is not on the class path (looked up next to "
                + anchor.getName() + ")");
    }

    // Tells whether the resource is a directory. A directory of a directory class path, and a directory entry of a jar, are found by the
    // class loader like a file, and reading one returns a listing or nothing. A resource with another protocol is read as it is.
    private static boolean isDirectory(URL url) throws IOException {
        if ("file".equals(url.getProtocol())) {
            try {
                return Files.isDirectory(Path.of(url.toURI()));
            } catch (URISyntaxException | IllegalArgumentException e) {
                return false;
            }
        }
        if (url.openConnection() instanceof JarURLConnection jar) {
            // a missing entry throws FileNotFoundException; no entry name is the jar itself
            JarEntry entry = jar.getJarEntry();
            return entry == null || entry.isDirectory();
        }
        return false;
    }

    /**
     * Decodes a fixture that holds the JSON of the {@code data} member into the result type of the operation.
     *
     * @param operation the operation whose descriptor decodes the data
     * @param mapper    the mapper
     * @param anchor    the class that the name is relative to
     * @param name      the name of the resource
     * @param <R>       the result type of the operation
     * @return the result, or {@code null} when the fixture is JSON {@code null}
     * @throws GraphQLClientException   with the code {@code decode-error} when the text does not fit the operation
     * @throws IllegalArgumentException when the name does not name a file, or the resource is missing, is a directory or is not valid
     *                                  UTF-8
     * @throws NullPointerException     when an argument is {@code null}
     */
    public static <R extends @Nullable Object> @Nullable R decodeData(OperationDescriptor<?, R> operation, JsonMapper mapper, Class<?> anchor, String name) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(mapper, "mapper");
        return operation.decodeData(mapper, resource(anchor, name));
    }

    /**
     * Decodes a fixture that holds a whole response into the response of the operation, with its errors and extensions.
     *
     * @param operation the operation whose descriptor decodes the response
     * @param mapper    the mapper
     * @param anchor    the class that the name is relative to
     * @param name      the name of the resource
     * @param <R>       the result type of the operation
     * @return the response, without an HTTP response
     * @throws GraphQLClientException   with the code {@code decode-error} when the text does not fit the operation
     * @throws IllegalArgumentException when the name does not name a file, or the resource is missing, is a directory or is not valid
     *                                  UTF-8
     * @throws NullPointerException     when an argument is {@code null}
     */
    public static <R extends @Nullable Object> GraphQLResponse<R> decodeResponse(OperationDescriptor<?, R> operation, JsonMapper mapper, Class<?> anchor,
                                                        String name) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(mapper, "mapper");
        return operation.decodeResponse(mapper, resource(anchor, name));
    }

    /**
     * Builds a {@code 200} reply that wraps a fixture of the {@code data} member as {@link Reply#data(String)} does. The fixture is
     * decoded first.
     *
     * @param operation the operation that the fixture must fit
     * @param mapper    the mapper
     * @param anchor    the class that the name is relative to
     * @param name      the name of the resource
     * @return the response, which can be refined as any other
     * @throws IllegalArgumentException when the name does not name a file, or the resource is missing, is a directory, is not valid UTF-8,
     *                                  is not valid JSON (text after the value included) or does not fit the operation
     * @throws NullPointerException     when an argument is {@code null}
     */
    public static Reply.Response dataReply(OperationDescriptor<?, ?> operation, JsonMapper mapper, Class<?> anchor, String name) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(mapper, "mapper");
        String text = resource(anchor, name);
        requireJson(mapper, name, text);
        fits(operation, name, () -> operation.decodeData(mapper, text));
        return Reply.data(text);
    }

    /**
     * Builds a {@code 200} reply with a whole-response fixture as its body, as {@link Reply#json(String)} does. The fixture is decoded
     * first.
     *
     * @param operation the operation that the fixture must fit
     * @param mapper    the mapper
     * @param anchor    the class that the name is relative to
     * @param name      the name of the resource
     * @return the response, which can be refined as any other, for example with {@code withStatus}
     * @throws IllegalArgumentException when the name does not name a file, or the resource is missing, is a directory, is not valid UTF-8,
     *                                  is not valid JSON (text after the value included) or does not fit the operation
     * @throws NullPointerException     when an argument is {@code null}
     */
    public static Reply.Response responseReply(OperationDescriptor<?, ?> operation, JsonMapper mapper, Class<?> anchor, String name) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(mapper, "mapper");
        String text = resource(anchor, name);
        requireJson(mapper, name, text);
        fits(operation, name, () -> operation.decodeResponse(mapper, text));
        return Reply.json(text);
    }

    // a descriptor reads the first JSON value and ignores the rest, but a reply sends the text as it is: text after the value would make
    // the body invalid JSON; the one byte order mark of a file is gone by now, so another one is refused
    private static void requireJson(JsonMapper mapper, String name, String text) {
        String fixture = "the fixture \"" + name + "\" ";
        if (text.isEmpty()) {
            throw new IllegalArgumentException(fixture + "is empty");
        }
        switch (JsonText.parse(mapper, text.getBytes(StandardCharsets.UTF_8))) {
            case JsonText.Parse.Tree ignored -> { }
            case JsonText.Parse.ByteOrderMark ignored ->
                    throw new IllegalArgumentException(fixture + "is not valid JSON (" + JsonText.BYTE_ORDER_MARK_MESSAGE + ")");
            case JsonText.Parse.Malformed malformed ->
                    throw new IllegalArgumentException(fixture + "is not valid JSON: " + malformed.cause());
            case JsonText.Parse.TextAfterValue ignored ->
                    throw new IllegalArgumentException(fixture + "has text after the JSON value");
        }
    }

    // runs the decoding of a fixture and turns its failure into one that names the fixture and the operation
    private static void fits(OperationDescriptor<?, ?> operation, String name, Runnable decoding) {
        try {
            decoding.run();
        } catch (GraphQLClientException e) {
            throw new IllegalArgumentException("the fixture \"" + name + "\" does not fit the operation " + operation.getName() + ": "
                    + e.getMessage(), e);
        }
    }

    // the name that the class loader is asked for, to say it in a message: an anchor in the unnamed package has no directory
    private static String path(Class<?> anchor, String name) {
        if (name.startsWith("/")) {
            return name.substring(1);
        }
        String directory = anchor.getPackageName().replace('.', '/');
        return directory.isEmpty() ? name : directory + "/" + name;
    }
}
