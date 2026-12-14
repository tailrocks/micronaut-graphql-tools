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
package io.micronaut.graphql.tools.codegen

import spock.lang.Specification
import spock.lang.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * The Kotlin compiler rejects a {@code DataLoaderKey} whose key or value type is not the one of the bean (#1415): the handle is typed
 * for a Kotlin caller too. The source is compiled by the Kotlin compiler of the build (K2) against the runtime of the library, in a
 * process of its own, and the diagnostic is read by its factory name ({@code -Xrender-internal-diagnostic-names}), not by its English text.
 */
class DataLoaderKeyKotlinSpec extends Specification {

    static final String HEADER = '''import io.micronaut.graphql.tools.execution.DataLoaderKey
import org.dataloader.BatchLoader
import org.dataloader.DataLoader
import org.dataloader.DataLoaderRegistry
import java.util.concurrent.CompletionStage

class AuthorLoader : BatchLoader<Long, String> {
    override fun load(keys: List<Long>): CompletionStage<List<String>> = TODO()
}

class NotALoader

'''

    @TempDir Path dir

    def "the handle of a loader with the types of the bean compiles in Kotlin"() {
        when:
        def result = compile(HEADER + '''fun good(registry: DataLoaderRegistry): DataLoader<Long, String> =
    DataLoaderKey.ofBatch(AuthorLoader::class.java).get(registry)
''')

    then:
        result.exit == 0
        result.errors == []
    }

    def "the handle of a loader used with other key and value types is a Kotlin compile error at the call"() {
        given:
        def source = HEADER + '''fun bad(registry: DataLoaderRegistry): DataLoader<String, String> =
    DataLoaderKey.ofBatch(AuthorLoader::class.java).get(registry)
'''
        def callLine = lineOf(source, 'DataLoaderKey.ofBatch')

        when:
        def result = compile(source)

        then: 'the compile fails with one error, reported on the call, naming the declared type'
        result.exit != 0
        result.errors.size() == 1
        result.errors[0] =~ /Source\.kt:${callLine}:\d+: error:/
        result.errors[0].contains("DataLoader<String, String>")
        result.errors[0].contains('[RETURN_TYPE_MISMATCH]')
    }

    def "a class that is no batch loader is a Kotlin compile error at the argument"() {
        given:
        def source = HEADER + '''fun bad(): DataLoaderKey<Long, String> = DataLoaderKey.ofBatch(NotALoader::class.java)
'''

        when:
        def result = compile(source)

        then: 'the argument is rejected, and the message names the class'
        result.exit != 0
        def mismatches = errorsOf(result, 'ARGUMENT_TYPE_MISMATCH')
        mismatches.size() == 1
        mismatches[0] =~ /Source\.kt:${lineOf(source, 'DataLoaderKey.ofBatch')}:\d+: error:/
        mismatches[0].contains("Class<NotALoader>")
    }

    def "the factory of an interface that the bean does not implement is a Kotlin compile error at the argument"() {
        given:
        def source = HEADER + '''fun bad(): DataLoaderKey<Long, String> = DataLoaderKey.ofMapped(AuthorLoader::class.java)
'''

        when:
        def result = compile(source)

        then: 'the argument is rejected, and the message names the bean and the interface that the factory expects'
        result.exit != 0
        def mismatches = errorsOf(result, 'ARGUMENT_TYPE_MISMATCH')
        mismatches.size() == 1
        mismatches[0] =~ /Source\.kt:${lineOf(source, 'DataLoaderKey.ofMapped')}:\d+: error:/
        mismatches[0].contains("Class<AuthorLoader>")
        mismatches[0].contains("MappedBatchLoader")
    }

    /** The errors with a diagnostic factory name, as {@code -Xrender-internal-diagnostic-names} renders it in brackets. */
    private static List<String> errorsOf(Map result, String factoryName) {
        result.errors.findAll { it.contains("error: [${factoryName}]") }
    }

    private static int lineOf(String source, String fragment) {
        source.readLines().findIndexOf { it.contains(fragment) } + 1
    }

    private Map compile(String source) {
        Path src = Files.createDirectories(dir.resolve('src'))
        Path out = Files.createDirectories(dir.resolve('classes'))
        Path file = src.resolve('Source.kt')
        Files.writeString(file, source)
        List<String> compiler = System.getProperty('codegen.kotlin.compiler').split(File.pathSeparator) as List<String>
        List<String> libraries = compiler.findAll { new File(it).name.startsWith('kotlin-stdlib') }
        String classPath = (System.getProperty('codegen.server.classpath').split(File.pathSeparator).toList() + libraries).join(File.pathSeparator)
        List<String> command = [new File(System.getProperty('java.home'), 'bin/java').toString(), '-cp', compiler.join(File.pathSeparator),
                                'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-jvm-target', '17', '-nowarn',
                                '-Xrender-internal-diagnostic-names', '-cp', classPath, '-d', out.toString(), file.toString()]
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start()
        String output = process.inputStream.text
        assert process.waitFor(5, TimeUnit.MINUTES): 'the Kotlin compiler did not finish'
        [exit: process.exitValue(), output: output, errors: output.readLines().findAll { it.contains(": error: ") }]
    }
}
