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
package io.micronaut.graphql.tools.client.internal;

import io.micronaut.core.annotation.Internal;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Reads a stamp ({@value GeneratorVersionGuard#STAMP}) of the generated code of a module, as UTF-8 like the generator writes it, so a
 * package name with a non-ASCII letter survives. Every failure names the stamp, because a class
 * path holds one stamp for each module and a bare message does not say which one is damaged.
 */
@Internal
final class StampFile {

    private StampFile() {
    }

    /**
     * Reads the properties of a stamp.
     *
     * @param stamp the location of the stamp
     * @return its properties
     * @throws IllegalStateException when the stamp is not a valid properties file, such as one with a malformed escape
     * @throws UncheckedIOException  when the stamp cannot be read
     */
    static Properties load(URL stamp) {
        Properties properties = new Properties();
        try (Reader in = new InputStreamReader(stamp.openStream(), StandardCharsets.UTF_8)) {
            properties.load(in);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("The stamp " + stamp + " is not a valid properties file: " + e.getMessage(), e);
        } catch (IOException e) {
            throw new UncheckedIOException("The stamp " + stamp + " cannot be read: " + e.getMessage(), e);
        }
        return properties;
    }
}
