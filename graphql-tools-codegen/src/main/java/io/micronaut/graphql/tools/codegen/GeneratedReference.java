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
package io.micronaut.graphql.tools.codegen;

import io.micronaut.graphql.tools.codegen.schema.CodegenVersionFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Checks the generated files against a reference directory, and refreshes that directory from the generated files.
 *
 * <p>The comparison is file by file. Line endings are LF on every platform: a CRLF in the reference or in the output is read as
 * LF. The version stamp of the generator is not compared, because it changes with every release of the library.</p>
 *
 * <p>The reference directory must lie inside a base directory, which is the project directory of the build. A symbolic link is rejected
 * with an {@link IllegalArgumentException} when it is the reference directory, one of its parents below the base directory, or an
 * entry below it, and so is a reference directory outside the base directory once its path is normalised: a check or a refresh never
 * reads or writes a file outside the project. Only the part of the path from the base directory down is tested. The base directory
 * itself and its parents name the project on the build host, such as {@code /var} on macOS, and are not part of the reviewed tree.</p>
 */
public final class GeneratedReference {

    private static final int CONTEXT = 3;

    /** Marks a last line that has no line terminator, so that it differs from the same line with one. */
    private static final String NO_EOL = "\0";

    private GeneratedReference() {
    }

    /**
     * Compares the generated files with the reference directory.
     *
     * @param baseDirectory      the project directory, which holds the reference directory
     * @param referenceDirectory the directory of the reviewed files, absolute or relative to the working directory
     * @param files              the generated files
     * @return the result, which passes when there is no missing file, no extra file and no difference
     * @throws IllegalArgumentException when the reference directory is not inside the base directory, is a symbolic link or has one
     *                                  as a parent below the base directory, or holds one
     */
    public static Check check(Path baseDirectory, Path referenceDirectory, List<GeneratedFile> files) {
        Map<String, String> generated = generated(files);
        Map<String, String> reference = read(root(baseDirectory, referenceDirectory));
        List<String> missing = new ArrayList<>();
        List<String> extra = new ArrayList<>();
        String firstDifference = null;
        String diff = null;
        Set<String> paths = new TreeSet<>(reference.keySet());
        paths.addAll(generated.keySet());
        for (String path : paths) {
            if (!generated.containsKey(path)) {
                missing.add(path);
            } else if (!reference.containsKey(path)) {
                extra.add(path);
            } else if (firstDifference == null && !reference.get(path).equals(generated.get(path))) {
                firstDifference = path;
                diff = unifiedDiff(path, reference.get(path), generated.get(path));
            }
        }
        return new Check(missing, extra, firstDifference, diff);
    }

    /**
     * Writes the generated files to the reference directory, and removes the reference files that are not generated. After a
     * refresh the check passes.
     *
     * @param baseDirectory      the project directory, which holds the reference directory
     * @param referenceDirectory the directory of the reviewed files, created when it does not exist
     * @param files              the generated files
     * @throws IllegalArgumentException when the reference directory is not inside the base directory, is a symbolic link or has one
     *                                  as a parent below the base directory, or holds one, or a generated path leaves it
     */
    public static void refresh(Path baseDirectory, Path referenceDirectory, List<GeneratedFile> files) {
        Path root = root(baseDirectory, referenceDirectory);
        Map<String, String> generated = generated(files);
        Map<String, String> existing = read(root);
        try {
            for (String path : existing.keySet()) {
                if (!generated.containsKey(path)) {
                    Files.delete(root.resolve(path));
                }
            }
            for (Map.Entry<String, String> entry : generated.entrySet()) {
                Path target = root.resolve(entry.getKey()).normalize();
                if (!target.startsWith(root)) {
                    throw new IllegalArgumentException("The generated path " + entry.getKey() + " is outside the reference directory " + root);
                }
                Files.createDirectories(target.getParent());
                Files.writeString(target, entry.getValue(), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * A SHA-256 digest of the files of a reference directory: their paths and their LF content, in path order. A build puts it into
     * its up-to-date fingerprint, so a changed reference file changes the fingerprint. A missing directory has the digest of no file.
     *
     * @param baseDirectory      the project directory, which holds the reference directory
     * @param referenceDirectory the directory of the reviewed files
     * @return the digest in hexadecimal
     * @throws IllegalArgumentException when the reference directory is not inside the base directory, is a symbolic link or has one
     *                                  as a parent below the base directory, or holds one
     */
    public static String digest(Path baseDirectory, Path referenceDirectory) {
        java.security.MessageDigest sha;
        try {
            sha = java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        for (Map.Entry<String, String> entry : read(root(baseDirectory, referenceDirectory)).entrySet()) {
            sha.update((entry.getKey() + "\0" + entry.getValue() + "\0").getBytes(StandardCharsets.UTF_8));
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) {
            hex.append(String.format("%02x", b));
        }
        return hex.toString();
    }

    private static Path root(Path baseDirectory, Path referenceDirectory) {
        Path base = baseDirectory.toAbsolutePath().normalize();
        Path root = referenceDirectory.toAbsolutePath().normalize();
        if (!root.startsWith(base) || root.equals(base)) {
            throw new IllegalArgumentException("The reference directory " + root + " is not inside the project directory " + base
                    + "; use a directory below the project directory");
        }
        Path component = base;
        for (Path name : base.relativize(root)) {
            component = component.resolve(name);
            if (Files.isSymbolicLink(component)) {
                throw new IllegalArgumentException("The reference directory " + root + (component.equals(root) ? " is a symbolic link"
                        : " is below the symbolic link " + component) + "; use the directory it points to, or replace the link with a directory");
            }
        }
        return root;
    }

    private static Map<String, String> generated(List<GeneratedFile> files) {
        Map<String, String> result = new TreeMap<>();
        for (GeneratedFile file : files) {
            if (CodegenVersionFile.PATH.equals(file.path())) {
                continue;
            }
            if (result.put(file.path(), lf(file.content())) != null) {
                throw new IllegalArgumentException("The generator produced " + file.path() + " twice");
            }
        }
        return result;
    }

    private static Map<String, String> read(Path root) {
        Map<String, String> result = new TreeMap<>();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) {
            return result;
        }
        try {
            List<Path> entries;
            try (Stream<Path> walk = Files.walk(root)) {
                entries = walk.toList();
            }
            for (Path file : entries) {
                if (Files.isSymbolicLink(file)) {
                    throw new IllegalArgumentException("The reference directory " + root + " holds the symbolic link " + root.relativize(file)
                            + "; replace it with a regular file or directory");
                }
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                String path = root.relativize(file).toString().replace('\\', '/');
                if (CodegenVersionFile.PATH.equals(path)) {
                    continue;
                }
                result.put(path, lf(Files.readString(file, StandardCharsets.UTF_8)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return result;
    }

    private static String lf(String text) {
        return text.replace("\r\n", "\n");
    }

    private static List<String> lines(String text) {
        if (text.isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>(List.of(text.split("\n", -1)));
        if (text.endsWith("\n")) {
            lines.remove(lines.size() - 1);
        } else {
            lines.set(lines.size() - 1, lines.get(lines.size() - 1) + NO_EOL);
        }
        return lines;
    }

    private static void appendLine(StringBuilder out, char marker, String line) {
        out.append(marker);
        if (line.endsWith(NO_EOL)) {
            out.append(line, 0, line.length() - NO_EOL.length()).append("\n\\ No newline at end of file\n");
        } else {
            out.append(line).append('\n');
        }
    }

    private static String unifiedDiff(String path, String expected, String actual) {
        List<String> a = lines(expected);
        List<String> b = lines(actual);
        int prefix = 0;
        while (prefix < a.size() && prefix < b.size() && a.get(prefix).equals(b.get(prefix))) {
            prefix++;
        }
        int suffix = 0;
        while (suffix < a.size() - prefix && suffix < b.size() - prefix
                && a.get(a.size() - 1 - suffix).equals(b.get(b.size() - 1 - suffix))) {
            suffix++;
        }
        int from = Math.max(0, prefix - CONTEXT);
        int tail = Math.min(CONTEXT, suffix);
        int aEnd = a.size() - suffix + tail;
        int bEnd = b.size() - suffix + tail;
        StringBuilder out = new StringBuilder();
        out.append("--- reference/").append(path).append('\n');
        out.append("+++ generated/").append(path).append('\n');
        out.append("@@ -").append(from + 1).append(',').append(aEnd - from)
                .append(" +").append(from + 1).append(',').append(bEnd - from).append(" @@\n");
        for (int i = from; i < prefix; i++) {
            appendLine(out, ' ', a.get(i));
        }
        for (int i = prefix; i < a.size() - suffix; i++) {
            appendLine(out, '-', a.get(i));
        }
        for (int i = prefix; i < b.size() - suffix; i++) {
            appendLine(out, '+', b.get(i));
        }
        for (int i = a.size() - suffix; i < aEnd; i++) {
            appendLine(out, ' ', a.get(i));
        }
        return out.toString();
    }

    /**
     * The result of a check.
     *
     * @param missing         the reference files that the generator did not produce
     * @param extra           the generated files that have no reference file
     * @param firstDifference the first file, in path order, whose content differs from the reference, or {@code null}
     * @param unifiedDiff     the unified diff of that file, or {@code null} when no file differs
     */
    public record Check(List<String> missing, List<String> extra, String firstDifference, String unifiedDiff) {

        /**
         * Whether the generated files are identical to the reference directory.
         *
         * @return {@code true} when there is no missing file, no extra file and no difference
         */
        public boolean passed() {
            return missing.isEmpty() && extra.isEmpty() && firstDifference == null;
        }
    }
}
