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
package io.micronaut.graphql.tools.corpus

import groovy.transform.CompileStatic

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

/**
 * The runtime backend: starts the compiled case through the real application context (the library's own beans, the
 * schema read by the library's discovery from the case's schema files) and reads the startup failure. The application
 * runs in a class loader of its own, so that Micronaut's caches see only the classes of the case. Jars that know nothing of
 * Micronaut or of the case (graphql-java, Groovy, Jackson and others) are loaded once for all cases, by a parent of that loader.
 */
@CompileStatic
final class RuntimeBinder implements Binder {

    /**
     * The jars that every case loads again: Micronaut and this library, whose static caches must see one case only, and what holds
     * global hooks or needs classes of these jars (Reactor, RxJava, Kotlin). The Gradle API jar holds copies of other libraries, so it
     * stays behind them. Directories of the class path are always loaded again.
     */
    private static final String LOADED_PER_CASE = /^(micronaut|graphql-tools|reactor|rxjava|kotlin|gradle).*/

    /** The loaders of the other jars, by their class path: a case with {@code runtime.without} has a class path of its own. */
    private static final ConcurrentMap<List<URI>, ClassLoader> SHARED = new ConcurrentHashMap<>()

    private final boolean introspect
    private final boolean executeCaseQuery
    private final StartupCache startups

    RuntimeBinder() {
        this(false, true)
    }

    /** Answers a startup that an earlier pass already made with the same inputs from {@code startups} (see {@link StartupCache}). */
    RuntimeBinder(StartupCache startups) {
        this(false, true, startups)
    }

    /** Keeps the original introspection-only mode used by the drift mutation runner. */
    RuntimeBinder(boolean introspect) {
        this(introspect, false)
    }

    RuntimeBinder(boolean introspect, boolean executeCaseQuery, StartupCache startups = null) {
        this.introspect = introspect
        this.executeCaseQuery = executeCaseQuery
        this.startups = startups
    }

    @Override
    String getName() {
        return 'runtime'
    }

    @Override
    Verdict bind(BindRequest request) {
        Map<String, Object> result = start(request)
        List<Finding> findings = ((List<List<String>>) result.get('findings')).collect { new Finding(it[0], it[1], it[2]) }
        String message = (String) result.get('message')
        if (findings.empty) {
            return Verdict.bound((String) result.get('manifest'), (String) result.get('responses'),
                    (Map<String, Object>) result.get('execution'), message)
        }
        return Verdict.failed(findings, message, (String) result.get('phase'))
    }

    /**
     * @return what the startup of the case says: the map of {@link CorpusStartup#start}, without a {@code failure}. With a
     * {@link StartupCache} it is the result of an earlier startup with the same inputs (a copy of it), or this startup's own.
     */
    Map<String, Object> start(BindRequest request) {
        CorpusCase corpusCase = request.corpusCase
        List<URL> urls = ([request.unchecked.classes] + request.unchecked.more).collect { it.toUri().toURL() }
        System.getProperty('java.class.path').split(File.pathSeparator).each {
            File entry = new File(it)
            if (!corpusCase.runtimeWithout.any { String prefix -> entry.name.startsWith(prefix) }) {
                urls.add(entry.toURI().toURL())
            }
        }
        // the schema is found by the library's discovery, as in an application: the case directory, and a jar for the files under jar/
        List<String> locations = ["file:${corpusCase.dir.toAbsolutePath()}/*.graphqls".toString()]
        List<Path> jarFiles = corpusCase.jarSchemaFiles()
        if (!jarFiles.empty) {
            locations.add('classpath*:graphql/**/*.graphqls')
        }
        if (startups == null) {
            return startup(request, urls, locations, jarFiles)
        }
        long keyStart = System.nanoTime()
        String key = startups.timed(keyStart, startups.key(request, introspect, executeCaseQuery, urls, locations))
        return startups.startup(key) { startup(request, urls, locations, jarFiles) }
    }

    private Map<String, Object> startup(BindRequest request, List<URL> classpath, List<String> locations, List<Path> jarFiles) {
        CorpusCase corpusCase = request.corpusCase
        List<List<URL>> parts = classpath.split { URL url ->
            String name = new File(url.toURI()).name
            name.endsWith('.jar') && !(name ==~ LOADED_PER_CASE)
        }
        List<URL> shared = parts[0]
        List<URL> urls = parts[1]
        ClassLoader parent = SHARED.computeIfAbsent(shared.collect { it.toURI() }) {
            new URLClassLoader(shared as URL[], ClassLoader.platformClassLoader)
        }
        if (!jarFiles.empty) {
            Files.createDirectories(request.work)
            Path jar = request.work.resolve('schema-dependency.jar')
            new JarOutputStream(Files.newOutputStream(jar)).withCloseable { JarOutputStream out ->
                out.putNextEntry(new JarEntry('graphql/'))
                out.closeEntry()
                jarFiles.each {
                    out.putNextEntry(new JarEntry("graphql/${it.fileName}".toString()))
                    out.write(Files.readAllBytes(it))
                    out.closeEntry()
                }
            }
            urls.add(jar.toUri().toURL())
        }
        URLClassLoader loader = new URLClassLoader(urls as URL[], parent)
        Thread thread = Thread.currentThread()
        ClassLoader previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = loader
            Map<String, Object> result = (Map<String, Object>) loader.loadClass(CorpusStartup.name)
                    .getMethod('start', Map, List, List, boolean, String)
                    .invoke(null, corpusCase.config, corpusCase.environments, locations, introspect,
                            executeCaseQuery ? corpusCase.executionQuery : null)
            if (result.containsKey('failure')) {
                throw new AssertionError("${corpusCase.name} [${request.language.dir}]: the startup failed outside the bindings: ${result.get('failure')}".toString())
            }
            return result
        } finally {
            thread.contextClassLoader = previous
            loader.close()
        }
    }

}
