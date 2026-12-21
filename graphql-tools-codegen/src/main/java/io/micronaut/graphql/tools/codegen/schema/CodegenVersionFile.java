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
package io.micronaut.graphql.tools.codegen.schema;

import io.micronaut.graphql.tools.codegen.GeneratedFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Properties;
import java.util.TreeSet;

/**
 * The file {@value #PATH}: it stamps the output of a module with the version of the generator that wrote it, as the property
 * {@value #VERSION_KEY}, and it names the packages of the generated types that a mapper has to know (the models, inputs and enums, and
 * in client mode the scalar codecs and the variables of the operations), as the property {@value #PACKAGES_KEY}. The client runtime
 * reads the version at startup and compares it with its own, and a client built without a mapper reads the packages to decode the
 * generated models. A stamp of an older generator has no packages. The generator writes it with
 * every successful run, next to the other generated resources, so the Gradle and the Maven plugin share one writer.
 */
public final class CodegenVersionFile {

    /** The path of the file, relative to a resource root or to the root of a jar. */
    public static final String PATH = "META-INF/micronaut-graphql-tools/codegen.properties";

    /** The property that holds the version of the generator. */
    public static final String VERSION_KEY = "version";

    /** The property that holds the packages of the generated types that a mapper needs, one comma separated, sorted line without repeats. */
    public static final String PACKAGES_KEY = "packages";

    private static final String VERSION_RESOURCE = "codegen-version.properties";

    private CodegenVersionFile() {
    }

    /**
     * The file for the output of a module, stamped with the version of this generator and no packages.
     *
     * @return the file
     */
    public static GeneratedFile of() {
        return of(version());
    }

    /**
     * The file for a given generator version, with no packages.
     *
     * @param version the version to stamp
     * @return the file
     */
    public static GeneratedFile of(String version) {
        return of(version, List.of());
    }

    /**
     * The file for the output of a module, stamped with the version of this generator and the packages of the generated types.
     *
     * @param packages the packages of the generated types, in any order and with repeats
     * @return the file
     */
    public static GeneratedFile of(Collection<String> packages) {
        return of(version(), packages);
    }

    /**
     * The file for a given generator version and the packages of the generated types.
     *
     * @param version  the version to stamp
     * @param packages the packages of the generated types, in any order and with repeats; they are written sorted, without repeats, on
     *                 one line, which is left out when there is no package
     * @return the file
     */
    public static GeneratedFile of(String version, Collection<String> packages) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(packages, "packages");
        StringBuilder content = new StringBuilder("# The version of the generator that wrote the code of this module.\n")
                .append(VERSION_KEY).append('=').append(version).append('\n');
        if (!packages.isEmpty()) {
            content.append(PACKAGES_KEY).append('=').append(String.join(",", new TreeSet<>(packages))).append('\n');
        }
        return new GeneratedFile(PATH, content.toString());
    }

    /**
     * The version of this generator, the version of the build that produced its jar.
     *
     * @return the version
     */
    public static String version() {
        Properties properties = new Properties();
        try (InputStream in = CodegenVersionFile.class.getResourceAsStream(VERSION_RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("The generator jar has no " + VERSION_RESOURCE);
            }
            properties.load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties.getProperty(VERSION_KEY);
    }
}
