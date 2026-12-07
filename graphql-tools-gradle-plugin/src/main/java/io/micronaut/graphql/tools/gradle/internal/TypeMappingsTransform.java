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

import io.micronaut.core.annotation.Internal;
import org.gradle.api.artifacts.transform.CacheableTransform;
import org.gradle.api.artifacts.transform.InputArtifact;
import org.gradle.api.artifacts.transform.TransformAction;
import org.gradle.api.artifacts.transform.TransformOutputs;
import org.gradle.api.artifacts.transform.TransformParameters;
import org.gradle.api.file.FileSystemLocation;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Classpath;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Reduces a dependency jar or directory to the one file that the generator reads from it, the type mappings file. The result is a
 * directory that holds the file at its path, or an empty directory, so a dependency that changes without changing its mappings leaves
 * the input of the generation task unchanged.
 */
@Internal
@CacheableTransform
public abstract class TypeMappingsTransform implements TransformAction<TransformParameters.None> {

    /** The artifact type of the result. */
    public static final String ARTIFACT_TYPE = "graphqlToolsTypeMappings";

    private static final String PATH = "META-INF/micronaut-graphql-tools/type-mappings.properties";

    /**
     * The jar or directory.
     *
     * @return the input
     */
    @InputArtifact
    @Classpath
    public abstract Provider<FileSystemLocation> getInputArtifact();

    @Override
    public void transform(TransformOutputs outputs) {
        File input = getInputArtifact().get().getAsFile();
        File result = outputs.dir(input.getName());
        Path target = result.toPath().resolve(PATH);
        try {
            if (input.isDirectory()) {
                Path file = input.toPath().resolve(PATH);
                if (Files.isRegularFile(file)) {
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } else if (input.isFile()) {
                copyFromJar(input, target);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + PATH + " of " + input, e);
        }
    }

    private static void copyFromJar(File jar, Path target) throws IOException {
        try (ZipFile zip = new ZipFile(jar)) {
            ZipEntry entry = zip.getEntry(PATH);
            if (entry != null && !entry.isDirectory()) {
                Files.createDirectories(target.getParent());
                try (InputStream in = zip.getInputStream(entry)) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (ZipException notAJar) {
            // an artifact that is no archive has no mappings file; the compiler reports a broken jar
        }
    }
}
