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
package io.micronaut.graphql.tools.gradle.internal;

import org.gradle.api.GradleException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeSet;

/**
 * Merges the codegen stamps of the specs of a module into the one stamp that the module publishes: the version that every spec stamped,
 * and the union of their packages. The writer of a stamp is the code generator, which the plugin does not load when it merges, so the
 * keys and the layout are repeated here; {@code CodegenStampsSpec} checks them against the generator.
 */
final class CodegenStamps {

    private static final String COMMENT = "# The version of the generator that wrote the code of this module.\n";
    private static final String VERSION_KEY = "version";
    private static final String PACKAGES_KEY = "packages";

    private CodegenStamps() {
    }

    /**
     * Merges the stamps.
     *
     * @param stamps the stamp of each spec that has one, by spec name, in the order the specs are merged; not empty
     * @return the first stamp itself when every stamp is the same, or else a stamp with the common version and the sorted union of the
     *         packages; a stamp of an older generator names none
     * @throws GradleException when two stamps carry different versions
     */
    static byte[] merge(Map<String, byte[]> stamps) {
        String firstSpec = null;
        byte[] first = null;
        String version = null;
        boolean same = true;
        TreeSet<String> packages = new TreeSet<>();
        for (Map.Entry<String, byte[]> entry : stamps.entrySet()) {
            Properties stamp = parse(entry.getValue());
            if (first == null) {
                firstSpec = entry.getKey();
                first = entry.getValue();
                version = stamp.getProperty(VERSION_KEY);
            } else {
                same &= Arrays.equals(first, entry.getValue());
                if (!Objects.equals(version, stamp.getProperty(VERSION_KEY))) {
                    throw new GradleException("The specs '" + firstSpec + "' and '" + entry.getKey()
                            + "' generated different codegen version stamps.");
                }
            }
            String names = stamp.getProperty(PACKAGES_KEY, "");
            for (String name : names.split(",")) {
                if (!name.isBlank()) {
                    packages.add(name.trim());
                }
            }
        }
        if (same) {
            return first;
        }
        StringBuilder merged = new StringBuilder(COMMENT);
        if (version != null) {
            merged.append(VERSION_KEY).append('=').append(version).append('\n');
        }
        if (!packages.isEmpty()) {
            merged.append(PACKAGES_KEY).append('=').append(String.join(",", packages)).append('\n');
        }
        return merged.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static Properties parse(byte[] stamp) {
        Properties properties = new Properties();
        try (Reader in = new InputStreamReader(new ByteArrayInputStream(stamp), StandardCharsets.UTF_8)) {
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }
}
