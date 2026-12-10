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
import io.micronaut.ast.groovy.TypeElementVisitorTransform
import org.codehaus.groovy.control.CompilationFailedException
import org.codehaus.groovy.control.CompilationUnit
import org.codehaus.groovy.control.CompilerConfiguration
import org.codehaus.groovy.control.Phases
import org.codehaus.groovy.control.messages.Message
import org.codehaus.groovy.control.messages.SimpleMessage
import org.codehaus.groovy.control.messages.SyntaxErrorMessage

import java.lang.reflect.Field
import java.nio.file.Files
import java.nio.file.Path

/**
 * In-process Groovy compilation over the test classpath. Micronaut's global AST transformation (micronaut-inject-groovy)
 * writes the bean definitions next to the classes, and runs the visitor of this module, as it does in a build. The compilation
 * runs in the calling thread; the options of this library travel as system properties here, the real Groovy carrier, so the
 * {@code micronaut.graphql.tools.processor.*} properties are set for one compilation and the properties are restored after it.
 *
 * <p>{@link #compile} switches the checks off, to build what the runner starts; {@link #compileChecked} is the compilation of a
 * build with the checks on. The errors of the visitor are errors of the compilation; its warnings go to the standard error
 * stream under Groovy, which is captured for the duration of the compilation.</p>
 */
@CompileStatic
final class GroovyCaseCompiler implements CheckedCaseCompiler {

    private static final String PREFIX = 'micronaut.graphql.tools.processor.'

    @Override
    Language getLanguage() {
        return Language.GROOVY
    }

    @Override
    CompiledCase compile(CorpusCase corpusCase, Path work) {
        List<Path> outputs = []
        for (SourceUnit unit : corpusCase.units(Language.GROOVY)) {
            CompiledCase compiled = compileUnit(unit, work.resolve('unit-' + outputs.size()), outputs, [(PREFIX + 'checks'): 'false'], corpusCase.processorAbsent())
            if (!compiled.success) {
                return new CompiledCase(false, outputs.empty ? compiled.classes : outputs.first(), compiled.errors, outputs.drop(1))
            }
            outputs.add(compiled.classes)
        }
        return new CompiledCase(true, outputs.first(), [], outputs.drop(1))
    }

    /** A case that splits its sources into modules is compiled module by module, each seeing the unchecked output of the modules before it. */
    @Override
    CompiledCase compileChecked(CorpusCase corpusCase, Path work) {
        Map<String, String> checked = CompileOptions.of(corpusCase, work)
        String prefixes = corpusCase.config[JavaCaseCompiler.ACCESSOR_PREFIXES_CONFIG]
        if (prefixes != null) {
            checked.put(JavaCaseCompiler.ACCESSOR_PREFIXES, prefixes)
        }
        String convention = corpusCase.config[JavaCaseCompiler.TYPE_CLASS_CONVENTION_CONFIG]
        if (convention != null) {
            checked.put(JavaCaseCompiler.TYPE_CLASS_CONVENTION, convention)
        }
        List<SourceUnit> units = corpusCase.units(Language.GROOVY)
        List<Path> dependencies = []
        List<String> errors = []
        List<String> warnings = []
        List<String> notes = []
        Path classes = null
        boolean success = true
        units.eachWithIndex { SourceUnit unit, int index ->
            CompiledCase compiled = compileUnit(unit, work.resolve('checked-' + index), dependencies, checked)
            classes = classes ?: compiled.classes
            success = success && compiled.success
            errors.addAll(compiled.errors)
            warnings.addAll(compiled.warnings)
            notes.addAll(compiled.notes)
            if (index < units.size() - 1) {
                dependencies.add(compileUnit(unit, work.resolve('unchecked-' + index), dependencies, [(PREFIX + 'checks'): 'false']).classes)
            }
        }
        return new CompiledCase(success, classes, errors, [], warnings, notes)
    }

    private CompiledCase compileUnit(SourceUnit source, Path work, List<Path> dependencies, Map<String, String> options, boolean processorless = false) {
        Path classes = Files.createDirectories(work.resolve('classes'))
        List<String> sources = source.sources.collect { it.toString() }
        List<String> classpath = dependencies.collect { it.toString() }
        List<Object> result
        if (processorless) {
            result = compileWithoutProcessor(sources, classes.toString(), classpath, options)
        } else {
            result = run(sources, classes.toString(), classpath, options)
        }
        return new CompiledCase((boolean) result[0], classes, (List<String>) result[1], [], (List<String>) result[2], (List<String>) result[3])
    }

    /**
     * Runs {@link #run} in the copy of this class that a {@link ProcessorlessLoader} loads, so that the Groovy compiler, Micronaut's
     * transformation and the visitors it finds are the ones of a class path without the processor.
     */
    private static List<Object> compileWithoutProcessor(List<String> sources, String classes, List<String> classpath, Map<String, String> options) {
        URLClassLoader isolated = ProcessorlessLoader.create()
        Thread thread = Thread.currentThread()
        ClassLoader previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = isolated
            return (List<Object>) isolated.loadClass(GroovyCaseCompiler.name)
                    .getMethod('run', List, String, List, Map)
                    .invoke(null, sources, classes, classpath, options)
        } finally {
            thread.contextClassLoader = previous
            isolated.close()
        }
    }

    /** @return {@code [success, errors, warnings, notes]}, with JDK types only, so that a copy of this class in another loader can answer */
    static List<Object> run(List<String> sources, String classes, List<String> dependencies, Map<String, String> options) {
        Properties saved = (Properties) System.properties.clone()
        PrintStream savedErr = System.err
        PrintStream savedOut = System.out
        ByteArrayOutputStream captured = new ByteArrayOutputStream()
        ByteArrayOutputStream capturedOut = new ByteArrayOutputStream()
        GroovyClassLoader loader = new GroovyClassLoader(GroovyCaseCompiler.classLoader)
        dependencies.each { loader.addClasspath(it) }
        forgetVisitors()
        try {
            System.properties.stringPropertyNames().findAll { it.startsWith(PREFIX) }.each { System.clearProperty(it) }
            options.each { String name, String value -> System.setProperty(name, value) }
            System.setErr(new PrintStream(captured, true, 'UTF-8'))
            System.setOut(new PrintStream(capturedOut, true, 'UTF-8'))
            CompilerConfiguration configuration = new CompilerConfiguration()
            configuration.targetDirectory = new File(classes)
            CompilationUnit unit = new CompilationUnit(configuration, null, loader)
            sources.each { unit.addSource(new File(it)) }
            try {
                unit.compile(Phases.OUTPUT)
            } catch (CompilationFailedException e) {
                List<String> errors = ((List<Message>) (e.unit?.errorCollector?.errors ?: [])).collect { text(it) }
                return [false, errors.empty ? [e.message] : errors, warnings(captured), notes(capturedOut)]
            }
            return [true, [], warnings(captured), notes(capturedOut)]
        } finally {
            System.setErr(savedErr)
            System.setOut(savedOut)
            loader.close()
            System.properties = saved
            forgetVisitors()
        }
    }

    /**
     * Micronaut keeps the loaded visitors of a compilation in a thread local until the last transformation of it removes them. A
     * compilation that fails never gets there, and the next compilation in the thread then runs the visitors on the state of the
     * failed one, without a {@code start} (the checks of the failed case, and its schema, would apply to the next case). A build that
     * keeps a compiler thread alive between compilations meets the same thing, which is why the runner clears it between cases.
     */
    private static void forgetVisitors() {
        ['loadedVisitors', 'beanDefinitionBuilders'].each { String name ->
            Field field = TypeElementVisitorTransform.getDeclaredField(name)
            field.accessible = true
            ((ThreadLocal<?>) field.get(null)).remove()
        }
    }

    private static String text(Message message) {
        if (message instanceof SyntaxErrorMessage) {
            return ((SyntaxErrorMessage) message).cause.originalMessage
        }
        return message instanceof SimpleMessage ? ((SimpleMessage) message).message : String.valueOf(message)
    }

    /** the notes that the standard output stream got (the visitor context of Groovy prints a note there): each starts with {@code Note: } on a line of its own */
    private static List<String> notes(ByteArrayOutputStream captured) {
        return captured.toString('UTF-8').split(/(?m)^Note: /).toList().drop(1).collect { it.trim() }
    }

    /** the warnings that the standard error stream got: each starts with {@code WARNING:} on a line of its own */
    private static List<String> warnings(ByteArrayOutputStream captured) {
        return captured.toString('UTF-8').split(/(?m)^WARNING: /).toList().drop(1).collect { it.trim() }
    }

}
