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
import java.io.UncheckedIOException;
import java.net.URL;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import java.util.TreeSet;

/**
 * The packages of the generated code, as the stamps ({@value GeneratorVersionGuard#STAMP}) of the modules on a class path name them.
 * A stamp of an older generator names none. A client without a mapper limits the mapper it builds to these packages.
 */
@Internal
final class GeneratedPackages {

    /** The key of the stamp that holds the packages, a comma separated list. */
    static final String KEY = "packages";

    private GeneratedPackages() {
    }

    /**
     * Reads the packages of every stamp that the class loader sees.
     *
     * @param loader the class loader that holds the stamps
     * @return the packages of all stamps, sorted and without repeats; empty when no stamp names one
     * @throws IllegalStateException when a stamp is not a valid properties file, or names something that is not a package
     * @throws UncheckedIOException  when a stamp cannot be read
     */
    static List<String> read(ClassLoader loader) {
        TreeSet<String> packages = new TreeSet<>();
        try {
            Enumeration<URL> stamps = loader.getResources(GeneratorVersionGuard.STAMP);
            while (stamps.hasMoreElements()) {
                URL stamp = stamps.nextElement();
                Properties properties = StampFile.load(stamp);
                for (String name : properties.getProperty(KEY, "").split(",")) {
                    String trimmed = name.trim();
                    if (!trimmed.isEmpty()) {
                        try {
                            packages.add(requireName(trimmed));
                        } catch (IllegalArgumentException e) {
                            throw new IllegalStateException("The stamp " + stamp + " names '" + trimmed + "' as a package of generated code, "
                                    + "and it is not a package name", e);
                        }
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return List.copyOf(packages);
    }

    /**
     * Checks a package name: identifiers separated by single dots.
     *
     * @param name the name
     * @return the name
     * @throws IllegalArgumentException when the name is not a package name
     */
    static String requireName(String name) {
        int start = 0;
        while (true) {
            int end = name.indexOf('.', start);
            if (!isIdentifier(name, start, end < 0 ? name.length() : end)) {
                throw new IllegalArgumentException("'" + name + "' is not a package name");
            }
            if (end < 0) {
                return name;
            }
            start = end + 1;
        }
    }

    private static boolean isIdentifier(String text, int from, int to) {
        if (from >= to || !Character.isJavaIdentifierStart(text.codePointAt(from))) {
            return false;
        }
        for (int i = from + Character.charCount(text.codePointAt(from)); i < to; ) {
            int c = text.codePointAt(i);
            if (!Character.isJavaIdentifierPart(c)) {
                return false;
            }
            i += Character.charCount(c);
        }
        return true;
    }
}
