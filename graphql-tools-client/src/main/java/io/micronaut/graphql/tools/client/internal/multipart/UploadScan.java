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
import io.micronaut.core.annotation.Nullable;
import io.micronaut.graphql.tools.client.Upload;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Collects the {@link Upload} values that the encoder of one request meets. While a scan is open on the calling thread, the
 * serializer of {@link Upload} writes a placeholder string that holds the position of the file, and {@link MultipartEncoder} replaces
 * each placeholder with {@code null} and records its path. Encoding is synchronous, so the scan belongs to the thread that encodes.
 */
@Internal
public final class UploadScan implements AutoCloseable {

    private static final ThreadLocal<UploadScan> CURRENT = new ThreadLocal<>();

    // Allocated by the first register(), so a request without a file pays nothing for the upload feature.
    private String nonce;
    private List<Upload> uploads;
    private Map<Upload, Integer> positions;

    private UploadScan() {
    }

    /**
     * Opens a scan for the encoding on this thread; close it when the encoding is done.
     *
     * @return the scan
     */
    public static UploadScan open() {
        UploadScan scan = new UploadScan();
        CURRENT.set(scan);
        return scan;
    }

    @Nullable
    static UploadScan current() {
        return CURRENT.get();
    }

    /**
     * Registers the file at its position. The same instance met again at another position gets the position of its first
     * meeting, so one file part is sent for it.
     *
     * @param upload the file
     * @return the placeholder of the file
     */
    String register(Upload upload) {
        if (uploads == null) {
            nonce = UUID.randomUUID().toString();
            uploads = new ArrayList<>();
            positions = new IdentityHashMap<>();
        }
        Integer position = positions.get(upload);
        if (position == null) {
            position = uploads.size();
            uploads.add(upload);
            positions.put(upload, position);
        }
        return prefix() + position;
    }

    /**
     * The prefix of the placeholders; only meaningful once a file was registered.
     *
     * @return the prefix
     */
    String prefix() {
        return "\u0000upload:" + nonce + ":";
    }

    List<Upload> uploads() {
        return uploads == null ? List.of() : uploads;
    }

    /**
     * Tells whether the request holds no file.
     *
     * @return {@code true} when no {@link Upload} was met
     */
    public boolean isEmpty() {
        return uploads == null;
    }

    @Override
    public void close() {
        CURRENT.remove();
    }
}
