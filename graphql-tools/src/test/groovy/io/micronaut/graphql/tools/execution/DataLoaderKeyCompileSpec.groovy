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
package io.micronaut.graphql.tools.execution

import org.codehaus.groovy.control.CompilationFailedException
import org.codehaus.groovy.control.CompilerConfiguration
import spock.lang.Specification

import javax.tools.Diagnostic
import javax.tools.DiagnosticCollector
import javax.tools.JavaCompiler
import javax.tools.JavaFileObject
import javax.tools.SimpleJavaFileObject
import javax.tools.ToolProvider
import java.nio.file.Files

import static java.util.Locale.ROOT

/**
 * A misspelled or ill-typed handle is rejected by the compiler, before the application runs: javac for Java and the static
 * type check of groovyc with {@code @CompileStatic}. Each negative case asserts the diagnostic of the compiler for that
 * mistake (the message fragment names the offending type or identifier), so a typo in the source cannot pass as a
 * different error. Kotlin is not compiled by this spec.
 */
class DataLoaderKeyCompileSpec extends Specification {

    private static final String HEADER = '''
        import io.micronaut.graphql.tools.execution.DataLoaderKey;
        import org.dataloader.BatchLoader;
        import org.dataloader.DataLoader;
        import java.util.List;
        import java.util.concurrent.CompletionStage;
        class Use {
            static class AuthorLoader implements BatchLoader<Long, String> {
                public CompletionStage<List<String>> load(List<Long> keys) { return null; }
            }
            static class NotALoader { }
        '''

    void "java compiles a handle whose types come from the bean"() {
        expect:
        javac("static DataLoader<Long, String> ok() { return DataLoaderKey.ofBatch(AuthorLoader.class).get((org.dataloader.DataLoaderRegistry) null); }").isEmpty()
    }

    void "java rejects a class that is no batch loader, with the inference failure naming the class"() {
        when:
        List<Diagnostic> errors = javac("static Object bad() { return DataLoaderKey.ofBatch(NotALoader.class); }")

        then:
        errors.any { it.code == CANT_APPLY && it.getMessage(ROOT).contains('io.micronaut.graphql.tools.execution.DataLoaderKey') && it.getMessage(ROOT).contains('java.lang.Class<Use.NotALoader>') }
    }

    void "java rejects a misspelled class as an unknown symbol"() {
        when:
        List<Diagnostic> errors = javac("static Object bad() { return DataLoaderKey.ofBatch(AuthorLoaders.class); }")

        then:
        Diagnostic error = errors.find { it.code == CANT_RESOLVE }
        error != null
        spanOf(error) == 'AuthorLoaders'
        lineOf(error).contains('DataLoaderKey.ofBatch(AuthorLoaders.class)')
        source(error).substring((int) error.endPosition).startsWith('.class')
    }

    void "java rejects key and value types that the bean does not have"() {
        when:
        List<Diagnostic> errors = javac("static DataLoader<String, String> bad() { return DataLoaderKey.ofBatch(AuthorLoader.class).get((org.dataloader.DataLoaderRegistry) null); }")

        then:
        errors.any { it.code == PROB_FOUND_REQ && it.getMessage(ROOT).contains('org.dataloader.DataLoader<java.lang.Long,java.lang.String>') }
    }

    void "java rejects the factory of an interface that the bean does not implement"() {
        when:
        List<Diagnostic> errors = javac("static Object bad() { return DataLoaderKey.ofMapped(AuthorLoader.class); }")

        then:
        errors.any { it.code == CANT_APPLY && it.getMessage(ROOT).contains('io.micronaut.graphql.tools.execution.DataLoaderKey') && it.getMessage(ROOT).contains('java.lang.Class<Use.AuthorLoader>') }
    }

    void "groovy with CompileStatic compiles a handle whose types come from the bean"() {
        expect:
        groovyc("DataLoader<Long, String> ok() { DataLoaderKey.ofBatch(AuthorLoader).get((org.dataloader.DataLoaderRegistry) null) }") == null
    }

    void "groovy with CompileStatic rejects key and value types that the bean does not have"() {
        when:
        String message = groovyc("DataLoader<String, String> bad() { DataLoaderKey.ofBatch(AuthorLoader).get((org.dataloader.DataLoaderRegistry) null) }")

        then:
        message != null
        message.contains('Incompatible generic argument types')
        message.contains('org.dataloader.DataLoader<java.lang.Long, java.lang.String>')
    }

    void "groovy with CompileStatic rejects a class that is no batch loader"() {
        when:
        String message = groovyc("Object bad() { DataLoaderKey.ofBatch(NotALoader) }")

        then:
        message != null
        message.contains('Cannot call <K,V> io.micronaut.graphql.tools.execution.DataLoaderKey#ofBatch')
        message.contains('[java.lang.Class<NotALoader>]')
    }

    void "groovy with CompileStatic rejects a misspelled class"() {
        when:
        String message = groovyc("Object bad() { DataLoaderKey.ofBatch(AuthorLoaders) }")

        then:
        message != null
        message.contains('The variable [AuthorLoaders] is undeclared')
    }

    void "groovy with CompileStatic rejects the factory of an interface that the bean does not implement"() {
        when:
        String message = groovyc("Object bad() { DataLoaderKey.ofMapped(AuthorLoader) }")

        then:
        message != null
        message.contains('Cannot call <K,V> io.micronaut.graphql.tools.execution.DataLoaderKey#ofMapped')
        message.contains('[java.lang.Class<AuthorLoader>]')
    }

    /**
     * javac diagnostic keys ({@code Diagnostic#getCode()}, the JDK's own {@code compiler.err.*} keys): stable across locales and
     * releases, unlike the English text and its spacing.
     */
    private static final String CANT_APPLY = 'compiler.err.cant.apply.symbol'
    private static final String CANT_RESOLVE = 'compiler.err.cant.resolve.location'
    private static final String PROB_FOUND_REQ = 'compiler.err.prob.found.req'

    /** The source text of the diagnostic, through the public JavaFileObject API. */
    private static String source(Diagnostic diagnostic) {
        diagnostic.source.getCharContent(true).toString()
    }

    /** The source characters the diagnostic points at, by its start and end offsets. */
    private static String spanOf(Diagnostic diagnostic) {
        source(diagnostic).substring((int) diagnostic.startPosition, (int) diagnostic.endPosition)
    }

    /** The full source line the diagnostic reports, by its 1-based line number. */
    private static String lineOf(Diagnostic diagnostic) {
        source(diagnostic).split('\n', -1)[(int) diagnostic.lineNumber - 1]
    }

    /** The javac diagnostics of the source, empty when it compiles. */
    private static List<Diagnostic> javac(String member) {
        JavaCompiler compiler = ToolProvider.systemJavaCompiler
        String source = HEADER + member + '\n}'
        JavaFileObject file = new SimpleJavaFileObject(URI.create('string:///Use.java'), JavaFileObject.Kind.SOURCE) {
            @Override
            CharSequence getCharContent(boolean ignoreEncodingErrors) {
                source
            }
        }
        def out = Files.createTempDirectory('handle-compile')
        try {
            def diagnostics = new DiagnosticCollector<JavaFileObject>()
            boolean ok = compiler.getTask(null, null, diagnostics,
                    ['-classpath', System.getProperty('java.class.path'), '-d', out.toString(), '-proc:none'], null, [file]).call()
            ok ? [] : new ArrayList<>(diagnostics.diagnostics)
        } finally {
            out.toFile().deleteDir()
        }
    }

    /** The groovyc diagnostic of the source, or null when it compiles. */
    private static String groovyc(String member) {
        String source = '''
            import io.micronaut.graphql.tools.execution.DataLoaderKey
            import org.dataloader.BatchLoader
            import org.dataloader.DataLoader
            import java.util.concurrent.CompletionStage
            class AuthorLoader implements BatchLoader<Long, String> {
                CompletionStage<List<String>> load(List<Long> keys) { null }
            }
            class NotALoader { }
            @groovy.transform.CompileStatic
            class Use {
        ''' + member + '\n}'
        CompilerConfiguration config = new CompilerConfiguration()
        try {
            new GroovyClassLoader(DataLoaderKeyCompileSpec.classLoader, config).parseClass(source, 'Use.groovy')
            null
        } catch (CompilationFailedException e) {
            e.message
        }
    }
}
