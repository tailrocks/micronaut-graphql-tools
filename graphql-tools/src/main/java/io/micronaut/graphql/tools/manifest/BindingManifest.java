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
package io.micronaut.graphql.tools.manifest;

import io.micronaut.core.annotation.Internal;
import io.micronaut.core.annotation.NonNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * What the schema is bound to: one line per schema coordinate, saying which Java member serves it, in the text format
 * {@code graphql-binding-manifest 2}. The format is specified, with its grammar, sorting and escape rules, in the guide
 * page "Binding Manifest". Available as a bean once the {@code GraphQL} bean is built when
 * {@code micronaut.graphql.tools.manifest.enabled} is set. It is also written at startup when
 * {@code micronaut.graphql.tools.manifest.path} is set.
 *
 * <p>The manifest is rendered when it is first read, not while the schema is bound, and without reflection: it is the
 * same text on the JVM and in a native image.</p>
 */
public final class BindingManifest {

    /** The first line of the manifest, which names the format and its version. */
    public static final String FORMAT = "# graphql-binding-manifest 2";

    private Supplier<Map.Entry<List<String>, List<String>>> renderer;
    private final Supplier<List<String>> generatedBindingsProjection;
    private final Supplier<List<String>> selectedGeneratedBindingsProjection;
    private volatile Content content;

    /**
     * @param renderer renders the header and the lines when the manifest is first read; for the library's own use
     */
    @Internal
    public BindingManifest(Supplier<Map.Entry<List<String>, List<String>>> renderer) {
        this(renderer, List::of, List::of);
    }

    /**
     * @param renderer renders the regular startup manifest
     * @param generatedBindingsProjection renders the matched generated candidate projection
     */
    @Internal
    public BindingManifest(Supplier<Map.Entry<List<String>, List<String>>> renderer,
                           Supplier<List<String>> generatedBindingsProjection) {
        this(renderer, generatedBindingsProjection, List::of);
    }

    /**
     * @param renderer renders the regular startup manifest
     * @param generatedBindingsProjection renders all schema-matched generated candidates
     * @param selectedGeneratedBindingsProjection renders the candidates accepted by the runtime binder
     */
    @Internal
    public BindingManifest(Supplier<Map.Entry<List<String>, List<String>>> renderer,
                           Supplier<List<String>> generatedBindingsProjection,
                           Supplier<List<String>> selectedGeneratedBindingsProjection) {
        this.renderer = renderer;
        this.generatedBindingsProjection = generatedBindingsProjection;
        this.selectedGeneratedBindingsProjection = selectedGeneratedBindingsProjection;
    }

    boolean isRendered() {
        return content != null;
    }

    private Content content() {
        Content result = content;
        if (result == null) {
            synchronized (this) {
                result = content;
                if (result == null) {
                    Map.Entry<List<String>, List<String>> rendered = renderer.get();
                    result = new Content(rendered.getKey(), rendered.getValue());
                    content = result;
                    renderer = null;
                }
            }
        }
        return result;
    }

    @NonNull
    public List<String> getHeader() {
        return content().header();
    }

    @NonNull
    public List<String> getLines() {
        return content().lines();
    }

    @NonNull
    public List<String> getDiagnostics() {
        return content().lines().stream().filter(it -> it.startsWith("!")).toList();
    }

    /**
     * @return the candidate projection selected during schema startup, or an empty list when no index matched
     */
    @Internal
    @NonNull
    public List<String> getGeneratedBindingsProjection() {
        return List.copyOf(generatedBindingsProjection.get());
    }

    /**
     * @return the generated candidates accepted by startup binding, or an empty list when none were selected
     */
    @Internal
    @NonNull
    public List<String> getSelectedGeneratedBindingsProjection() {
        return List.copyOf(selectedGeneratedBindingsProjection.get());
    }

    @NonNull
    public String render() {
        StringBuilder builder = new StringBuilder();
        Content rendered = content();
        rendered.header().forEach(it -> builder.append(it).append('\n'));
        rendered.lines().forEach(it -> builder.append(it).append('\n'));
        return builder.toString();
    }

    /**
     * Writes {@link #render()} to a file in UTF-8, creating its parent directories.
     *
     * @param path the file
     * @throws IOException if the file cannot be written
     */
    public void write(@NonNull Path path) throws IOException {
        Path parent = path.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(path, render(), StandardCharsets.UTF_8);
    }

    record Content(List<String> header, List<String> lines) {
        Content {
            header = List.copyOf(header);
            lines = List.copyOf(lines);
        }
    }

}
