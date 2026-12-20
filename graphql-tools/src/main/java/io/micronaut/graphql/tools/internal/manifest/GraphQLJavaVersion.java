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
package io.micronaut.graphql.tools.internal.manifest;

import graphql.GraphQL;
import io.micronaut.core.annotation.Internal;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.util.Enumeration;
import java.util.jar.Manifest;

/**
 * The version of graphql-java that the binding runs on. {@link #get()} is the version of the binding manifest, found by a scan of
 * the manifests of the class loader; {@link #ofOwnJar()} is the version for the startup check of the floor, which reads the one
 * manifest of the jar that holds {@code GraphQL}.
 */
@Internal
public final class GraphQLJavaVersion {

    private static final String MANIFEST = "META-INF/MANIFEST.MF";
    private static final String GRAPHQL_CLASS = "graphql/GraphQL.class";
    private static final String UNKNOWN = "unknown";

    private GraphQLJavaVersion() {
    }

    /**
     * @return the first {@code Bundle-Version} of a manifest on the class loader whose {@code Bundle-SymbolicName} is graphql-java,
     * {@code 23.1} for {@code 23.1.0}, or {@code unknown}
     */
    static String get() {
        try {
            Enumeration<URL> resources = GraphQL.class.getClassLoader().getResources(MANIFEST);
            while (resources.hasMoreElements()) {
                try (InputStream inputStream = resources.nextElement().openStream()) {
                    Manifest manifest = new Manifest(inputStream);
                    if ("graphql-java".equals(manifest.getMainAttributes().getValue("Bundle-SymbolicName"))) {
                        String version = version(manifest);
                        if (version != null) {
                            return version;
                        }
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
        }
        return UNKNOWN;
    }

    /**
     * Reads the manifest of the jar that holds {@code GraphQL} and nothing else: the classpath is never scanned, so a stray older
     * graphql-java jar cannot be the answer.
     *
     * @return the {@code Bundle-Version} of that jar, {@code 23.1} for {@code 23.1.0}, or {@code unknown} when the class is not in a
     * jar, the manifest cannot be read, the manifest is not graphql-java's (a fat jar keeps the application's) or has no version
     * (graphql-java 26 jars carry none)
     */
    public static String ofOwnJar() {
        try {
            return ofJarOf(GraphQL.class.getClassLoader().getResource(GRAPHQL_CLASS));
        } catch (RuntimeException e) {
            return UNKNOWN;
        }
    }

    /**
     * @param type the URL of {@code graphql/GraphQL.class}, or {@code null} when there is none
     * @return the version, see {@link #ofOwnJar()}
     */
    static String ofJarOf(URL type) {
        Manifest manifest = manifestOfJar(type);
        if (manifest == null || !isGraphQLJava(manifest)) {
            return UNKNOWN;
        }
        String version = version(manifest);
        return version != null ? version : UNKNOWN;
    }

    private static Manifest manifestOfJar(URL type) {
        if (type == null || !"jar".equals(type.getProtocol())) {
            return null;
        }
        String external = type.toExternalForm();
        int separator = external.lastIndexOf("!/");
        if (separator < 0) {
            return null;
        }
        try (InputStream inputStream = URI.create(external.substring(0, separator + 2) + MANIFEST).toURL().openStream()) {
            return new Manifest(inputStream);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Both headers are in the jars of 20.2 to 25.0; the jars of 26.x have only the module name. */
    private static boolean isGraphQLJava(Manifest manifest) {
        return "graphql-java".equals(manifest.getMainAttributes().getValue("Bundle-SymbolicName"))
                || "com.graphqljava".equals(manifest.getMainAttributes().getValue("Automatic-Module-Name"));
    }

    private static String version(Manifest manifest) {
        String version = manifest.getMainAttributes().getValue("Bundle-Version");
        return version == null || version.isBlank() ? null : version.replaceFirst("^(\\d+\\.\\d+)\\.0$", "$1");
    }

}
