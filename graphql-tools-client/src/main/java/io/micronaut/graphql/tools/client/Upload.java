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

import io.micronaut.core.annotation.Internal;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A file that a request sends for a variable of the {@code Upload} scalar. A request that holds at least one {@code Upload}, as a
 * variable, as a field of an input object or as an element of a list, is sent as {@code multipart/form-data} in the format of the GraphQL
 * multipart request specification: the {@code operations} part with {@code null} where each file goes, the {@code map} part that names
 * the path of each file, and one part for each file. A request without an {@code Upload} is sent as JSON, as before.
 *
 * <p>On the JDK HTTP transport, a client that the standalone builder creates cannot send an upload, because the application context
 * registers the writer for the multipart body. Create the client from the application context instead.</p>
 *
 * <p>The file has one of three forms:
 * <ul>
 *     <li>{@link #ofBytes(String, String, byte[])}: bytes in memory. The request can be sent again, so a retry is safe.</li>
 *     <li>{@link #ofPath(Path)}: a file on disk, whose content is read when the request body is encoded. On the JDK HTTP transport the
 *     whole multipart body is held in memory before it is sent. The request can be sent again, so a retry is safe.</li>
 *     <li>{@link #ofStream(String, String, InputStream, long)}: an input stream. A stream can be read once, so the {@code Upload} can
 *     be sent once: a request that is sent a second time, such as a retry of a Micronaut {@code @Retryable} method, fails at once with
 *     the code {@link GraphQLClientException#UPLOAD_ERROR} before anything is sent. Use the other forms for a request that is retried.</li>
 * </ul>
 *
 * <p>The file name must not be empty or hold a quote, a backslash or a control character, and the content type must be a media type;
 * otherwise the factory throws an {@code IllegalArgumentException}.</p>
 *
 * <p>Limits: the file name is sent as UTF-8 in the {@code Content-Disposition} header, with no RFC 5987 encoding, so a server that
 * reads the header as ASCII may garble a non-ASCII name. The length of a stream must be the number of bytes that it holds; a stream of
 * another length fails the request with {@link GraphQLClientException#UPLOAD_ERROR}. The path of a file in the {@code map} part joins
 * the variable names with a dot, so a key that holds a dot is ambiguous. The {@code getBytes}, {@code getPath}, {@code getStreamLength}
 * and {@code asStream} methods are for
 * the client and are not API; they are public only because the encoder is in another package.</p>
 *
 * <p>An {@code Upload} can only be sent in the body of a POST request, so a query that is sent with {@code method = GET} cannot carry one.</p>
 *
 * @since 1.0.0
 */
public final class Upload {

    private static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

    private final String fileName;
    private final String contentType;
    private final byte @Nullable [] bytes;
    private final @Nullable Path path;
    private final @Nullable InputStream stream;
    private final long length;
    private final AtomicBoolean consumed = new AtomicBoolean();

    private Upload(String fileName, @Nullable String contentType, byte @Nullable [] bytes, @Nullable Path path, @Nullable InputStream stream, long length) {
        this.fileName = checkFileName(Objects.requireNonNull(fileName, "fileName"));
        this.contentType = contentType == null ? DEFAULT_CONTENT_TYPE : checkContentType(contentType);
        this.bytes = bytes;
        this.path = path;
        this.stream = stream;
        this.length = length;
    }

    private static String checkFileName(String name) {
        if (name.isEmpty() || name.chars().anyMatch(c -> c < 0x20 || c == 0x7f || c == '"' || c == '\\')) {
            throw new IllegalArgumentException("The file name of an Upload must not be empty or hold a quote, a backslash or a control character");
        }
        return name;
    }

    private static String checkContentType(String type) {
        if (!type.matches("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+*-]+( *; *[^\\r\\n]*)?")) {
            throw new IllegalArgumentException("The content type of an Upload must be a media type such as image/png: " + type);
        }
        return type;
    }

    /**
     * Creates a file from bytes.
     *
     * @param fileName    the file name that the server sees
     * @param contentType the media type of the content, such as {@code image/png}, or {@code null} for {@code application/octet-stream}
     * @param content     the content, which is not copied
     * @return the file
     */
    public static Upload ofBytes(String fileName, @Nullable String contentType, byte[] content) {
        return new Upload(fileName, contentType, Objects.requireNonNull(content, "content"), null, null, content.length);
    }

    /**
     * Creates a file from an input stream. The client reads the stream once, to its end, when it builds the request, and closes the
     * stream after reading it, also when the read fails. The client owns the stream from then on: the caller must not read or close it.
     * This {@code Upload} cannot be sent twice, and a request that fails before it is sent also uses the stream up.
     *
     * @param fileName    the file name that the server sees
     * @param contentType the media type of the content, or {@code null} for {@code application/octet-stream}
     * @param content     the stream
     * @param length      the number of bytes that the stream holds
     * @return the file
     */
    public static Upload ofStream(String fileName, @Nullable String contentType, InputStream content, long length) {
        if (length < 0) {
            throw new IllegalArgumentException("length must not be negative");
        }
        return new Upload(fileName, contentType, null, null, Objects.requireNonNull(content, "content"), length);
    }

    /**
     * Creates a file from a path, with the name of the file and {@code application/octet-stream}.
     *
     * @param path the file, whose content is read when the request body is encoded
     * @return the file
     */
    public static Upload ofPath(Path path) {
        return ofPath(path, null, null);
    }

    /**
     * Creates a file from a path.
     *
     * @param path        the file, whose content is read when the request body is encoded
     * @param fileName    the file name that the server sees, or {@code null} for the name of the file
     * @param contentType the media type of the content, or {@code null} for {@code application/octet-stream}
     * @return the file
     */
    public static Upload ofPath(Path path, @Nullable String fileName, @Nullable String contentType) {
        Objects.requireNonNull(path, "path");
        Path name = path.getFileName();
        return new Upload(fileName != null ? fileName : name == null ? "file" : name.toString(), contentType, null, path, null, -1);
    }

    /**
     * Returns the file name that the server sees.
     *
     * @return the file name
     */
    public String getFileName() {
        return fileName;
    }

    /**
     * Returns the media type of the content.
     *
     * @return the media type
     */
    public String getContentType() {
        return contentType;
    }

    /**
     * Tells whether the file is an input stream, which a request can send once.
     *
     * @return {@code true} for a stream
     */
    public boolean isStream() {
        return stream != null;
    }

    /**
     * Returns the bytes of an in-memory file. For use by the client, not API.
     *
     * @return the bytes, or {@code null} when the file is a path or a stream
     */
    @Internal
    public byte @Nullable [] getBytes() {
        return bytes;
    }

    /**
     * Returns the path of a file on disk. For use by the client, not API.
     *
     * @return the path, or {@code null} when the file is bytes or a stream
     */
    @Internal
    public @Nullable Path getPath() {
        return path;
    }

    /**
     * Returns the number of bytes of a stream. For use by the client, not API.
     *
     * @return the length
     */
    @Internal
    public long getStreamLength() {
        return length;
    }

    /**
     * Takes the stream of the file for sending, which marks it as read. This method is single-use: the stream can be taken once, when
     * the request is built, and a second call throws. For use by the client, not API.
     *
     * @return the stream, or {@code null} when the file is bytes or a path
     * @throws GraphQLClientException with the code {@link GraphQLClientException#UPLOAD_ERROR} when the stream was taken before
     */
    @Internal
    public @Nullable InputStream asStream() {
        if (!consumed.compareAndSet(false, true)) {
            throw new GraphQLClientException(GraphQLClientException.UPLOAD_ERROR,
                    "The stream of the upload '" + fileName + "' was already sent and cannot be read again, so the request is not retried; "
                            + "create a new Upload, or use bytes or a path, which can be sent again");
        }
        return stream;
    }
}
