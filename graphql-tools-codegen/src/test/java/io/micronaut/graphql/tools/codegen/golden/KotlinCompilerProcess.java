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
package io.micronaut.graphql.tools.codegen.golden;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The one launcher of the Kotlin compiler for the tests: {@code K2JVMCompiler} from the system property {@code codegen.kotlin.compiler}
 * in a process of its own, because it does not share a class path with the tests. The output is read on a thread while the process
 * runs, so the timeout applies to a compiler that hangs and does not end the output, and a compiler that writes more than a pipe holds
 * does not block.
 */
public final class KotlinCompilerProcess {

    /** How long a compiler may run. */
    public static final Duration TIMEOUT = Duration.ofMinutes(5);

    private KotlinCompilerProcess() {
    }

    /**
     * The result of a run.
     *
     * @param success whether the compiler exited with 0
     * @param output  what the compiler wrote, standard output and standard error together
     */
    public record Result(boolean success, String output) {
    }

    /**
     * Runs the compiler without its own standard library or reflection library, for JVM target 17 and without warnings.
     *
     * @param arguments the further compiler arguments: the class path, the output directory and the sources
     * @return the result of the run
     * @throws AssertionError when the compiler does not finish in {@link #TIMEOUT}
     */
    public static Result run(List<String> arguments) {
        List<String> command = new ArrayList<>(List.of(new File(System.getProperty("java.home"), "bin/java").toString(),
                "-Xss16m", "-cp", property("codegen.kotlin.compiler"), "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-no-stdlib", "-no-reflect",
                "-jvm-target", "17", "-nowarn"));
        command.addAll(arguments);
        return execute(command, TIMEOUT);
    }

    /**
     * The Kotlin standard library entries of the compiler class path, which the sources compile against.
     *
     * @return the paths of the {@code kotlin-stdlib} jars
     */
    public static List<String> standardLibrary() {
        return Arrays.stream(property("codegen.kotlin.compiler").split(File.pathSeparator))
                .filter(entry -> new File(entry).getName().startsWith("kotlin-stdlib")).toList();
    }

    /**
     * The Kotlin standard library as class loader URLs, for loading the classes that kotlinc compiled.
     *
     * @return the URLs of the {@code kotlin-stdlib} jars
     */
    public static List<URL> standardLibraryUrls() {
        return standardLibrary().stream().map(entry -> {
            try {
                return new File(entry).toURI().toURL();
            } catch (MalformedURLException e) {
                throw new UncheckedIOException(e);
            }
        }).toList();
    }

    /**
     * Reads a system property that the build sets for the tests.
     *
     * @param name the name of the property
     * @return its value
     * @throws IllegalStateException when it is not set
     */
    public static String property(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException("The system property " + name + " is not set");
        }
        return value;
    }

    static Result execute(List<String> command, Duration timeout) {
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            Process started = process;
            CompletableFuture<String> output = new CompletableFuture<>();
            Thread reader = new Thread(() -> {
                try {
                    output.complete(new String(started.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
                } catch (IOException e) {
                    output.completeExceptionally(e);
                }
            }, "kotlinc-output");
            reader.setDaemon(true);
            reader.start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new AssertionError("The Kotlin compiler did not finish in " + timeout.toSeconds() + " seconds");
            }
            return new Result(process.exitValue() == 0, output.get(30, TimeUnit.SECONDS));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new AssertionError("The output of the Kotlin compiler could not be read", e);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }
}
