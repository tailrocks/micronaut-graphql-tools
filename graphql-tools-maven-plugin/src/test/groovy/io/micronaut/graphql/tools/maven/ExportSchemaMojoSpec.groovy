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
package io.micronaut.graphql.tools.maven

import io.micronaut.graphql.tools.internal.GraphQLSchemaExportMain
import org.apache.maven.execution.MavenSession
import org.apache.maven.plugin.MojoExecutionException
import org.apache.maven.plugin.logging.SystemStreamLog
import org.apache.maven.project.MavenProject
import org.apache.maven.toolchain.Toolchain
import org.apache.maven.toolchain.ToolchainManager
import spock.lang.Specification
import spock.lang.TempDir
import spock.util.concurrent.PollingConditions

import javax.xml.parsers.DocumentBuilderFactory
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class ExportSchemaMojoSpec extends Specification {

    @TempDir
    Path dir

    def "skip avoids starting export and leaves no output"() {
        given:
        def output = dir.resolve('target/graphql-schema')
        def mojo = new ExportSchemaMojo()
        mojo.setLog(new SystemStreamLog())
        mojo.@outputDirectory = output.toFile()
        mojo.@skip = true

        when:
        mojo.execute()

        then:
        !Files.exists(output)
    }

    def "an explicit Java executable takes precedence over the build-context toolchain"() {
        expect:
        SchemaExportProcess.javaExecutable('/custom/jdk/bin/java', null, null) == '/custom/jdk/bin/java'
    }

    def "the active Maven build-context JDK toolchain is used before the JVM fallback"() {
        given:
        def session = Stub(MavenSession)
        def toolchain = Stub(Toolchain) {
            findTool('java') >> '/toolchain/jdk/bin/java'
        }
        def manager = Stub(ToolchainManager) {
            getToolchainFromBuildContext('jdk', session) >> toolchain
        }

        expect:
        SchemaExportProcess.javaExecutable(null, manager, session) == '/toolchain/jdk/bin/java'
    }

    def "the JVM running Maven is the final Java executable fallback"() {
        given:
        def executable = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("windows") ? "java.exe" : "java"

        expect:
        SchemaExportProcess.javaExecutable(null, null, null) == Path.of(System.getProperty("java.home"), "bin", executable).toString()
    }

    def "a failed child removes previous final artifacts"() {
        given:
        def output = dir.resolve('target/graphql-schema')
        Files.createDirectories(output)
        Files.writeString(output.resolve('schema.graphqls'), 'stale schema')
        Files.writeString(output.resolve('introspection.json'), 'stale introspection')

        when:
        SchemaExportProcess.run([], dir.toFile(), output.toFile(), dir.resolve('missing-java').toString(), null, null, new SystemStreamLog())

        then:
        thrown(MojoExecutionException)
        !Files.exists(output.resolve('schema.graphqls'))
        !Files.exists(output.resolve('introspection.json'))
    }

    def "malformed child output does not prevent publishing complete files"() {
        given:
        def output = dir.resolve('target/graphql-schema')
        Files.writeString(dir.resolve('child.release'), 'release')
        Path childClasspath = Path.of(GraphQLSchemaExportMain.class.protectionDomain.codeSource.location.toURI())
        def mojo = exportMojo(output, dir, [childClasspath.toString()], null)

        when:
        mojo.execute()

        then:
        Files.readString(output.resolve('schema.graphqls')) == 'schema'
        Files.readString(output.resolve('introspection.json')) == '{}'
    }

    def "reports a blocked export while clearing the other owned file and preserving unrelated content"() {
        given:
        def output = dir.resolve('target/graphql-schema')
        Files.createDirectories(output)
        def blocked = output.resolve('schema.graphqls')
        Files.createDirectory(blocked)
        Files.writeString(blocked.resolve('keep.txt'), 'blocking content')
        def staleIntrospection = output.resolve('introspection.json')
        Files.writeString(staleIntrospection, 'stale introspection')
        def unrelated = output.resolve('unrelated.txt')
        Files.writeString(unrelated, 'unrelated content')
        def mojo = exportMojo(output, dir, [], dir.resolve('missing-java').toString())

        when:
        mojo.execute()

        then:
        MojoExecutionException failure = thrown()
        failure.cause instanceof IOException
        failure.cause.message.contains(blocked.toString())
        Files.isDirectory(blocked)
        Files.readString(blocked.resolve('keep.txt')) == 'blocking content'
        !Files.exists(staleIntrospection)
        Files.readString(unrelated) == 'unrelated content'
    }

    def "interrupting export stops the child and clears staging before returning"() {
        given:
        def output = dir.resolve('target/graphql-schema')
        Files.createDirectories(output)
        Files.writeString(output.resolve('schema.graphqls'), 'stale schema')
        Files.writeString(output.resolve('introspection.json'), 'stale introspection')
        def ready = dir.resolve('child.ready')
        def release = dir.resolve('child.release')

        AtomicReference<Throwable> failure = new AtomicReference<>()
        AtomicLong childPid = new AtomicLong()
        AtomicReference<Path> stagingDirectory = new AtomicReference<>()
        AtomicBoolean interruptRestoredAtReturn = new AtomicBoolean()
        AtomicBoolean childAliveAtReturn = new AtomicBoolean(true)
        AtomicBoolean stagingExistsAtReturn = new AtomicBoolean(true)
        Thread exporter = null
        Path childClasspath = Path.of(GraphQLSchemaExportMain.class.protectionDomain.codeSource.location.toURI())
        def mojo = exportMojo(output, dir, [childClasspath.toString()], null)
        exporter = new Thread({
            try {
                mojo.execute()
                failure.set(new AssertionError('Interrupted schema export returned normally.'))
            } catch (Throwable exception) {
                failure.set(exception)
            } finally {
                interruptRestoredAtReturn.set(Thread.currentThread().isInterrupted())
                long pid = childPid.get()
                childAliveAtReturn.set(pid > 0 && ProcessHandle.of(pid).map { it.isAlive() }.orElse(false))
                Path staging = stagingDirectory.get()
                stagingExistsAtReturn.set(staging != null && Files.exists(staging))
            }
        } as Runnable)
        exporter.setDaemon(true)

        when:
        exporter.start()
        new PollingConditions(timeout: 10, delay: 0.02).eventually {
            assert Files.isRegularFile(ready): "The child did not publish its ready witness. Export failure: ${failure.get()}"
        }
        List<String> childWitness = Files.readAllLines(ready)
        childPid.set(Long.parseLong(childWitness.get(0)))
        stagingDirectory.set(Path.of(childWitness.get(1)))
        assert Files.isRegularFile(stagingDirectory.get().resolve('child.started'))
        assert ProcessHandle.of(childPid.get()).map { it.isAlive() }.orElse(false)
        exporter.interrupt()
        exporter.join(TimeUnit.SECONDS.toMillis(3))

        then:
        !exporter.isAlive()
        failure.get() instanceof MojoExecutionException
        failure.get().cause instanceof InterruptedException
        interruptRestoredAtReturn.get()
        !childAliveAtReturn.get()
        !stagingExistsAtReturn.get()
        !Files.exists(output.resolve('schema.graphqls'))
        !Files.exists(output.resolve('introspection.json'))

        cleanup:
        if (release != null) {
            Files.writeString(release, 'release')
        }
        exporter?.interrupt()
        exporter?.join(TimeUnit.SECONDS.toMillis(5))
        if (childPid != null && childPid.get() == 0 && ready != null) {
            try {
                new PollingConditions(timeout: 5, delay: 0.02).eventually { assert Files.isRegularFile(ready) }
            } catch (AssertionError neverPublished) {
                // no child started: the checks below find no pid and clean nothing
            }
        }
        if (childPid != null && childPid.get() == 0 && ready != null && Files.isRegularFile(ready)) {
            List<String> lateWitness = Files.readAllLines(ready)
            childPid.set(Long.parseLong(lateWitness.get(0)))
            stagingDirectory.set(Path.of(lateWitness.get(1)))
        }
        exporter?.join(TimeUnit.SECONDS.toMillis(5))
        long pid = childPid == null ? 0 : childPid.get()
        if (pid > 0) {
            def process = ProcessHandle.of(pid)
            if (process.isPresent() && process.get().isAlive()) {
                process.get().destroyForcibly()
            }
            if (process.isPresent()) {
                process.get().onExit().get(5, TimeUnit.SECONDS)
            }
        }
    }

    private ExportSchemaMojo exportMojo(Path output, Path workingDirectory, List<String> classpath, String executable) {
        def project = Stub(MavenProject) {
            getRuntimeClasspathElements() >> classpath
            getBasedir() >> workingDirectory.toFile()
        }
        def mojo = new ExportSchemaMojo()
        mojo.setLog(new SystemStreamLog())
        mojo.@project = project
        mojo.@outputDirectory = output.toFile()
        mojo.@javaExecutable = executable
        mojo
    }

    def "the descriptor binds export after classes, accepts the executable override, and injects the toolchain manager"() {
        given:
        def root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(getClass().getResourceAsStream('/META-INF/maven/plugin.xml')).documentElement
        def mojos = root.getElementsByTagName('mojo')
        def descriptor = (0..<mojos.length).collect { mojos.item(it) }.find { mojo ->
            mojo.getElementsByTagName('goal').item(0).textContent == 'export-schema'
        }
        def parameters = descriptor.getElementsByTagName('parameter')
        def javaExecutable = (0..<parameters.length).collect { parameters.item(it) }.find { parameter ->
            parameter.getElementsByTagName('name').item(0).textContent == 'javaExecutable'
        }

        expect:
        descriptor.getElementsByTagName('phase').item(0).textContent == 'process-classes'
        descriptor.getElementsByTagName('requiresDependencyResolution').item(0).textContent == 'runtime'
        descriptor.getElementsByTagName('implementation').item(0).textContent == ExportSchemaMojo.name
        javaExecutable.getElementsByTagName('type').item(0).textContent == 'java.lang.String'
        descriptor.getElementsByTagName('role').item(0).textContent == 'org.apache.maven.toolchain.ToolchainManager'
        descriptor.getElementsByTagName('javaExecutable').item(0).textContent == '${micronaut.graphql.tools.schema.export.java.executable}'
        descriptor.getElementsByTagName('field-name').item(0).textContent == 'toolchainManager'
    }
}
