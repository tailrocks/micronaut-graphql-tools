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
package io.micronaut.graphql.tools.client.internal.multipart;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.type.Argument;
import io.micronaut.core.type.MutableHeaders;
import io.micronaut.http.HttpHeaders;
import io.micronaut.http.MediaType;
import io.micronaut.http.annotation.Produces;
import io.micronaut.http.body.MessageBodyWriter;
import io.micronaut.http.client.multipart.MultipartBody;
import io.micronaut.http.client.multipart.MultipartDataFactory;
import io.micronaut.http.codec.CodecException;
import jakarta.inject.Singleton;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;

/**
 * Writes a {@link MultipartBody} as {@code multipart/form-data} for a transport that has no multipart encoding of its own. The JDK
 * HTTP client finds a writer for the body type and the media type, and fails without one; the Netty client encodes a
 * {@link MultipartBody} itself and never calls this writer.
 *
 * <p>The body is built in memory. Each part is framed as RFC 7578 describes: a boundary line, the header fields of the part, a blank
 * line and the content. The boundary is chosen here, so the writer also sets the {@code Content-Type} header that carries it.</p>
 */
@Internal
@Singleton
@Produces(MediaType.MULTIPART_FORM_DATA)
final class MultipartBodyWriter implements MessageBodyWriter<MultipartBody> {

    private static final String CRLF = "\r\n";

    @Override
    public void writeTo(Argument<MultipartBody> type, MediaType mediaType, MultipartBody body, MutableHeaders outgoingHeaders,
                        OutputStream outputStream) throws CodecException {
        String boundary = "graphql-tools-" + UUID.randomUUID();
        List<Section> sections = body.getData(new SectionFactory());
        outgoingHeaders.set(HttpHeaders.CONTENT_TYPE, MediaType.MULTIPART_FORM_DATA + "; boundary=" + boundary);
        try {
            for (Section section : sections) {
                section.writeTo(outputStream, boundary);
            }
            outputStream.write(bytes("--" + boundary + "--" + CRLF));
        } catch (IOException e) {
            throw new CodecException("The multipart body could not be written: " + e.getMessage(), e);
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * One part of the body. The factory creates it with its header fields; for a file the content is set afterwards, so the part is
     * written only once the whole body is known.
     */
    private static final class Section {

        private final String name;
        private final String fileName;
        private final MediaType contentType;
        private final String transferEncoding;
        private Object content;

        Section(String name, String fileName, MediaType contentType, String transferEncoding, Object content) {
            this.name = name;
            this.fileName = fileName;
            this.contentType = contentType;
            this.transferEncoding = transferEncoding;
            this.content = content;
        }

        void writeTo(OutputStream out, String boundary) throws IOException {
            StringBuilder head = new StringBuilder("--").append(boundary).append(CRLF)
                    .append("Content-Disposition: form-data; name=\"").append(name).append('"');
            if (fileName != null) {
                head.append("; filename=\"").append(fileName).append('"');
            }
            head.append(CRLF);
            if (contentType != null) {
                head.append(HttpHeaders.CONTENT_TYPE).append(": ").append(contentType).append(CRLF);
            }
            if (transferEncoding != null) {
                head.append("Content-Transfer-Encoding: ").append(transferEncoding).append(CRLF);
            }
            out.write(bytes(head.append(CRLF).toString()));
            writeContent(out);
            out.write(bytes(CRLF));
        }

        private void writeContent(OutputStream out) throws IOException {
            if (content instanceof byte[] data) {
                out.write(data);
            } else if (content instanceof File file) {
                Files.copy(file.toPath(), out);
            } else if (content instanceof InputStream stream) {
                stream.transferTo(out);
            } else if (content instanceof String text) {
                out.write(bytes(text));
            } else {
                throw new IllegalStateException("The content of the part '" + name + "' was not set");
            }
        }
    }

    private static final class SectionFactory implements MultipartDataFactory<Section> {

        @Override
        public Section createFileUpload(String name, String fileName, MediaType contentType, String transferEncoding, Charset charset,
                                        long length) {
            return new Section(name, fileName, contentType, transferEncoding, null);
        }

        @Override
        public Section createAttribute(String name, String value) {
            return new Section(name, null, null, null, value);
        }

        @Override
        public void setContent(Section section, Object content) {
            section.content = content;
        }
    }
}
