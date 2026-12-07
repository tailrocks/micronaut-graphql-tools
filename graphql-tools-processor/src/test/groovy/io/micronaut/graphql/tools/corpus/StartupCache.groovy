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

import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.FileVisitResult
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Supplier

/**
 * Lets the two judging passes of one case share a startup that has the same inputs (the {@code [kotlin]} pass and the
 * {@code [post-compile kotlin]} pass of the Kotlin corpus start the same compiled case with the same options twice).
 *
 * <p>The key is a SHA-256 over every input of {@link RuntimeBinder#start}: the two mode flags, the runtime configuration, the
 * environments, the schema locations, the execution query, the content of the schema files the library reads (the case directory and
 * the dependency jar), the content of every file of the compiled output of the case, and the path, size and modification time of
 * every other class path entry (a library is looked at on every key; a directory of the class path, which is the build output of the
 * test itself and which no case writes to, is looked at once by each cache). A case that differs in any of them, in any language,
 * starts again.</p>
 *
 * <p>What is kept is a deep copy, made of JDK types only (maps, lists, strings, numbers, booleans), so that it holds no class loader of a
 * case, and every reader gets a deep copy of its own: one pass cannot change what the other reads. A result with any other type
 * is not kept, and a startup that throws is never kept: the next caller starts again, as it did before there was a cache. The
 * cache lives as long as its owner (one spec in one JVM); the cases never share a class loader or a context, only the finished
 * result of a startup.</p>
 */
@CompileStatic
final class StartupCache {

    private static final byte COLON = 58 as byte

    private final ConcurrentMap<String, Map<String, Object>> kept = new ConcurrentHashMap<>()
    private final AtomicInteger started = new AtomicInteger()
    private final AtomicInteger reused = new AtomicInteger()
    private final AtomicInteger notKept = new AtomicInteger()
    private final AtomicLong keyNanos = new AtomicLong()
    private final ConcurrentMap<String, String> directories = new ConcurrentHashMap<>()

    /**
     * @param key     the {@link #key} of the startup
     * @param startup what starts the case, once for a key unless its result cannot be kept
     * @return the result of the startup: the one it computed, or a copy of the one an earlier caller computed for the same key
     */
    Map<String, Object> startup(String key, Supplier<Map<String, Object>> startup) {
        Map<String, Object> earlier = kept.get(key)
        if (earlier != null) {
            reused.incrementAndGet()
            return (Map<String, Object>) copyOf(earlier)
        }
        Map<String, Object> result = startup.get()
        started.incrementAndGet()
        try {
            kept.putIfAbsent(key, (Map<String, Object>) copyOf(result))
        } catch (NotKeepable ignored) {
            notKept.incrementAndGet()
        }
        return result
    }

    /** @return how many startups were made */
    int started() {
        return started.get()
    }

    /** @return how many startups were answered from an earlier one */
    int reused() {
        return reused.get()
    }

    /** @return how many results could not be kept (they hold something other than JDK values) */
    int notKept() {
        return notKept.get()
    }

    /**
     * Adds the time spent to compute a key, which is the cost of the cache.
     *
     * @return the key
     */
    String timed(long startedAtNanos, String key) {
        keyNanos.addAndGet(System.nanoTime() - startedAtNanos)
        return key
    }

    /** @return a line for the timing report */
    String report() {
        return "startups: ${started()} made, ${reused()} reused, ${notKept()} not kept, keys computed in ${keyNanos.get().intdiv(1_000_000)} ms".toString()
    }

    /** The result of a startup is not made of JDK values only: it is not kept. */
    private static final class NotKeepable extends RuntimeException {

        NotKeepable(String message) {
            super(message, null, false, false)
        }
    }

    private static Object copyOf(Object value) {
        if (value == null || value instanceof String || value instanceof Boolean || value instanceof Integer ||
                value instanceof Long || value instanceof Short || value instanceof Byte || value instanceof Double ||
                value instanceof Float || value instanceof BigInteger || value instanceof BigDecimal) {
            return value
        }
        if (value instanceof Map) {
            Map<Object, Object> copy = new LinkedHashMap<>()
            ((Map<Object, Object>) value).each { Object k, Object v -> copy.put(copyOf(k), copyOf(v)) }
            return copy
        }
        if (value instanceof List) {
            List<Object> copy = new ArrayList<>()
            ((List<Object>) value).each { Object item -> copy.add(copyOf(item)) }
            return copy
        }
        throw new NotKeepable(value.getClass().name)
    }

    /**
     * @param request          the case, as bound
     * @param introspect       whether the startup runs the introspection query
     * @param executeCaseQuery whether the startup runs the execution query of the case
     * @param classpath        the class path of the application of the case, as it is handed to its class loader (without the dependency jar)
     * @param locations        the schema locations handed to the library
     * @return the key of the startup: the digest of everything it reads
     */
    String key(BindRequest request, boolean introspect, boolean executeCaseQuery, List<URL> classpath, List<String> locations) {
        CorpusCase corpusCase = request.corpusCase
        MessageDigest digest = MessageDigest.getInstance('SHA-256')
        put(digest, 'startup-key-1')
        put(digest, introspect.toString())
        put(digest, executeCaseQuery.toString())
        put(digest, corpusCase.name)
        put(digest, request.language.dir)
        put(digest, corpusCase.dir.toAbsolutePath().toString())
        put(digest, corpusCase.config.size().toString())
        corpusCase.config.each { String name, String value ->
            put(digest, name)
            put(digest, value)
        }
        put(digest, corpusCase.environments.size().toString())
        corpusCase.environments.each { String environment -> put(digest, environment) }
        put(digest, locations.size().toString())
        locations.each { String location -> put(digest, location) }
        put(digest, executeCaseQuery ? 'query' : 'no query')
        put(digest, executeCaseQuery ? corpusCase.executionQuery : null)
        // the files the library reads: the schema files of the case directory and of the dependency jar
        corpusCase.schemaFiles().sort { it.fileName.toString() }.each { Path file -> entry(digest, file, true) }
        put(digest, 'jar')
        corpusCase.jarSchemaFiles().sort { it.fileName.toString() }.each { Path file -> entry(digest, file, true) }
        // the compiled output of the case, read in full; the rest of the class path by what identifies a file on disk
        List<Path> outputs = ([request.unchecked.classes] + request.unchecked.more).collect { it.toAbsolutePath() }
        put(digest, classpath.size().toString())
        classpath.each { URL url ->
            Path entry = Path.of(url.toURI()).toAbsolutePath()
            put(digest, entry.toString())
            tree(digest, entry, outputs.contains(entry))
        }
        return digest.digest().encodeHex().toString()
    }

    private void tree(MessageDigest digest, Path root, boolean contents) {
        if (!Files.exists(root)) {
            put(digest, 'missing')
        } else if (Files.isDirectory(root)) {
            put(digest, 'directory')
            // the output of the case is read in full every time; a directory of the class path (the build output of the test itself) is
            // read once by this cache: no case writes to it, and the libraries are single files that are looked at every time
            put(digest, contents ? directoryDigest(root, true) : directories.computeIfAbsent(root.toString()) { String ignored -> directoryDigest(root, false) })
        } else {
            entry(digest, root, contents)
        }
    }

    private static String directoryDigest(Path root, boolean contents) {
        List<Path> files = []
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (attributes.regularFile) {
                    files.add(file)
                }
                return FileVisitResult.CONTINUE
            }
        })
        files.sort { it.toString() }
        MessageDigest digest = MessageDigest.getInstance('SHA-256')
        files.each { Path file ->
            put(digest, root.relativize(file).toString())
            entry(digest, file, contents)
        }
        return digest.digest().encodeHex().toString()
    }

    private static void entry(MessageDigest digest, Path file, boolean contents) {
        put(digest, file.fileName.toString())
        if (contents) {
            put(digest, 'content')
            byte[] bytes = Files.readAllBytes(file)
            put(digest, Integer.toString(bytes.length))
            digest.update(bytes)
        } else {
            put(digest, 'stat')
            put(digest, Long.toString(Files.size(file)))
            put(digest, Long.toString(Files.getLastModifiedTime(file).toMillis()))
        }
    }

    /** Adds a length-prefixed string, so that two different lists of strings cannot give the same bytes. */
    private static void put(MessageDigest digest, String text) {
        if (text == null) {
            digest.update('-:'.getBytes(StandardCharsets.UTF_8))
            return
        }
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8)
        digest.update(Integer.toString(bytes.length).getBytes(StandardCharsets.UTF_8))
        digest.update(COLON)
        digest.update(bytes)
    }

}
