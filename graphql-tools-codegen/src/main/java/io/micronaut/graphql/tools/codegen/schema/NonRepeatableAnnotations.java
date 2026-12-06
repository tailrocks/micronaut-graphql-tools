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

import java.io.IOException;
import java.lang.annotation.Repeatable;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/**
 * Tells whether an annotation class that the dependencies hold is confirmed not to be declared {@code @Repeatable}. A class that the
 * dependencies do not hold, such as one of the module that is being built, is not confirmed either way.
 */
final class NonRepeatableAnnotations implements Predicate<String>, AutoCloseable {

    private final URLClassLoader loader;

    private NonRepeatableAnnotations(URLClassLoader loader) {
        this.loader = loader;
    }

    static NonRepeatableAnnotations of(Collection<Path> dependencies) {
        List<URL> urls = new ArrayList<>();
        for (Path path : dependencies) {
            try {
                urls.add(path.toUri().toURL());
            } catch (MalformedURLException e) {
                // an unreadable entry holds no class that can be checked
            }
        }
        return new NonRepeatableAnnotations(new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader()));
    }

    @Override
    public boolean test(String className) {
        try {
            Class<?> type = Class.forName(className, false, loader);
            return type.isAnnotation() && !type.isAnnotationPresent(Repeatable.class);
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    @Override
    public void close() {
        try {
            loader.close();
        } catch (IOException e) {
            // closing the loader failed: the checks have run
        }
    }
}
