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
import io.micronaut.graphql.tools.client.Upload;
import io.micronaut.graphql.tools.client.exceptions.GraphQLClientException;
import io.micronaut.serde.Encoder;
import io.micronaut.serde.Serializer;
import jakarta.inject.Singleton;

import java.io.IOException;

/**
 * Encodes an {@link Upload} as the placeholder of the open {@link UploadScan}. Outside the body of a POST request, where no scan is
 * open, a file cannot be sent and the encoding fails.
 */
@Internal
@Singleton
final class UploadSerializer implements Serializer<Upload> {

    @Override
    public void serialize(Encoder encoder, EncoderContext context, Argument<? extends Upload> type, Upload value) throws IOException {
        UploadScan scan = UploadScan.current();
        if (scan == null) {
            throw new GraphQLClientException(GraphQLClientException.UPLOAD_ERROR,
                    "An Upload can only be sent in the body of a POST request, not in the URL of a GET request");
        }
        encoder.encodeString(scan.register(value));
    }
}
