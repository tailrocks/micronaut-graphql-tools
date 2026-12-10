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

import javax.tools.JavaCompiler
import javax.tools.JavaFileObject
import javax.tools.SimpleJavaFileObject
import javax.tools.ToolProvider
import java.nio.file.Files

/**
 * A misspelled or ill-typed handle is rejected by the compiler, before the application runs: javac for Java and the static
 * type check of groovyc. The Kotlin compiler applies the same bound on the same factory signatures.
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

    void "java compiles a handle whose types come from the bean, and rejects the other shapes"() {
        expect:
        javac("static DataLoader<Long, String> ok() { return DataLoaderKey.ofBatch(AuthorLoader.class).get((org.dataloader.DataLoaderRegistry) null); }") == []

        and: 'a class that is no batch loader'
        !javac("static Object bad() { return DataLoaderKey.ofBatch(NotALoader.class); }").isEmpty()

        and: 'a misspelled class'
        !javac("static Object bad() { return DataLoaderKey.ofBatch(AuthorLoaders.class); }").isEmpty()

        and: 'key and value types that the bean does not have'
        !javac("static DataLoader<String, String> bad() { return DataLoaderKey.ofBatch(AuthorLoader.class).get((org.dataloader.DataLoaderRegistry) null); }").isEmpty()

        and: 'the factory of another interface'
        !javac("static Object bad() { return DataLoaderKey.ofMapped(AuthorLoader.class); }").isEmpty()
    }

    void "groovy with CompileStatic compiles a handle whose types come from the bean, and rejects the other shapes"() {
        expect:
        groovyc("DataLoader<Long, String> ok() { DataLoaderKey.ofBatch(AuthorLoader).get((org.dataloader.DataLoaderRegistry) null) }")

        when:
        groovyc("DataLoader<String, String> bad() { DataLoaderKey.ofBatch(AuthorLoader).get((org.dataloader.DataLoaderRegistry) null) }")

        then:
        thrown(CompilationFailedException)

        when:
        groovyc("Object bad() { DataLoaderKey.ofBatch(NotALoader) }")

        then:
        thrown(CompilationFailedException)

        when:
        groovyc("Object bad() { DataLoaderKey.ofBatch(AuthorLoaders) }")

        then:
        thrown(CompilationFailedException)
    }

    private static List<String> javac(String member) {
        JavaCompiler compiler = ToolProvider.systemJavaCompiler
        String source = HEADER + member + '\n}'
        JavaFileObject file = new SimpleJavaFileObject(URI.create('string:///Use.java'), JavaFileObject.Kind.SOURCE) {
            @Override
            CharSequence getCharContent(boolean ignoreEncodingErrors) {
                source
            }
        }
        def out = Files.createTempDirectory('handle-compile')
        def diagnostics = new javax.tools.DiagnosticCollector<JavaFileObject>()
        boolean ok = compiler.getTask(null, null, diagnostics,
                ['-classpath', System.getProperty('java.class.path'), '-d', out.toString(), '-proc:none'], null, [file]).call()
        out.toFile().deleteDir()
        ok ? [] : new ArrayList<>(diagnostics.diagnostics).collect { it.getMessage(null) }
    }

    private static boolean groovyc(String member) {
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
        new GroovyClassLoader(DataLoaderKeyCompileSpec.classLoader, config).parseClass(source, 'Use.groovy')
        true
    }
}
