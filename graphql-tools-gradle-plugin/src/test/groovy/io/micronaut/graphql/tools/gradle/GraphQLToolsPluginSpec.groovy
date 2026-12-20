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
package io.micronaut.graphql.tools.gradle

import io.micronaut.graphql.tools.codegen.Options
import io.micronaut.graphql.tools.gradle.options.Language
import io.micronaut.graphql.tools.gradle.options.Mode
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JvmImplementation
import org.gradle.jvm.toolchain.JvmVendorSpec
import org.gradle.testfixtures.ProjectBuilder
import spock.lang.Specification

class GraphQLToolsPluginSpec extends Specification {

    def "the generator is declared at the version of the plugin"() {
        given:
        def project = ProjectBuilder.builder().build()

        when:
        project.pluginManager.apply('io.micronaut.graphql.tools')

        then:
        !GraphQLToolsExtension.methods*.name.contains('getVersion')
        project.configurations.graphqlToolsCodegen.dependencies.collect { "${it.group}:${it.name}:${it.version}" } ==
                ["io.micronaut.graphql.tools:micronaut-graphql-tools-codegen:${System.getProperty('plugin.version')}"]
    }

    def "the download task has the defaults of the timeouts and of the limit of the response, which a build can set"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def task = project.tasks.named('downloadGraphQLSchema', DownloadGraphQLSchemaTask).get()

        expect:
        task.connectTimeout.get() == java.time.Duration.ofSeconds(10)
        task.readTimeout.get() == java.time.Duration.ofSeconds(30)
        task.maxResponseBytes.get() == 16L * 1024 * 1024

        when:
        task.maxResponseBytes = 1_000_000L

        then:
        task.maxResponseBytes.get() == 1_000_000L
    }

    def "the generator configurations are a bucket and a resolvable classpath"() {
        given:
        def project = ProjectBuilder.builder().build()

        when:
        project.pluginManager.apply('io.micronaut.graphql.tools')

        then:
        !project.configurations.graphqlToolsCodegen.canBeResolved
        project.configurations.graphqlToolsCodegenClasspath.canBeResolved
        project.configurations.graphqlToolsCodegenClasspath.extendsFrom == [project.configurations.graphqlToolsCodegen] as Set
    }

    def "post-compile verification uses the main runtime classpath and follows classes"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('io.micronaut.graphql.tools')

        expect:
        project.tasks.findByName('verifyGraphQL') == null

        when:
        project.pluginManager.apply('java')
        def java = project.extensions.getByType(JavaPluginExtension)
        int javaVersion = Runtime.version().feature()
        java.toolchain.languageVersion.set(JavaLanguageVersion.of(javaVersion))

        then:
        def task = project.tasks.getByName('verifyGraphQL') as VerifyGraphQLTask
        task.group == 'verification'
        task.dependsOn.contains('classes')
        task.javaLanguageVersion.present
        task.runtimeClasspath.files == java.sourceSets.main.runtimeClasspath.files
        task.javaLanguageVersion.get() == javaVersion
        task.manifestFile.get().asFile == project.layout.buildDirectory.file('reports/graphql-tools/binding.manifest').get().asFile
    }

    def "post-compile verification observes toolchain constraints configured after the plugin"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('io.micronaut.graphql.tools')
        project.pluginManager.apply('java')
        def java = project.extensions.getByType(JavaPluginExtension)
        def task = project.tasks.getByName('verifyGraphQL') as VerifyGraphQLTask
        int javaVersion = Runtime.version().feature()
        JvmVendorSpec vendor = JvmVendorSpec.matching('unavailable-late-toolchain-vendor')
        java.toolchain.languageVersion.set(JavaLanguageVersion.of(javaVersion))
        java.toolchain.vendor.set(vendor)
        java.toolchain.implementation.set(JvmImplementation.J9)
        java.toolchain.nativeImageCapable.set(false)

        expect:
        task.javaLanguageVersion.get() == javaVersion
        task.javaVendor.get() == vendor
        task.javaImplementationJ9.get()
        !task.javaNativeImageCapable.get()
    }

    def "codegen configures the main spec and a name creates another spec with its own task"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        when:
        extension.codegen { it.packageName.set('example') }
        extension.codegen('client') { it.mode.set(Mode.CLIENT) }

        then:
        extension.codegenSpecs.names == ['main', 'client'] as SortedSet
        extension.codegenSpecs.getByName('main').packageName.get() == 'example'
        project.tasks.findByName('generateGraphQL') instanceof GenerateGraphQLTask
        project.tasks.findByName('generateClientGraphQL') instanceof GenerateGraphQLTask
        project.tasks.getByName('generateClientGraphQL').outputDirectory.get().asFile.path.endsWith('generated/sources/graphqlTools/client')
    }

    def "the container of specs is empty until a build configures one, and codegen of main creates the spec main"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('java')
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        expect:
        extension.codegenSpecs.isEmpty()
        project.tasks.findByName('mergeGraphQLResources') == null
        project.tasks.findByName('generateGraphQL') == null
        project.configurations.implementation.dependencies.isEmpty()

        when:
        extension.codegen('main') { it.packageName.set('example') }

        then:
        extension.codegenSpecs.names == ['main'] as SortedSet
        project.tasks.findByName('generateGraphQL') instanceof GenerateGraphQLTask
        project.tasks.findByName('mergeGraphQLResources') != null
    }

    def "the language is Java, also when the Groovy plugin is applied"() {
        given:
        def java = ProjectBuilder.builder().build()
        def groovy = ProjectBuilder.builder().build()

        when:
        java.pluginManager.apply('io.micronaut.graphql.tools')
        groovy.pluginManager.apply('groovy')
        groovy.pluginManager.apply('io.micronaut.graphql.tools')
        java.extensions.getByType(GraphQLToolsExtension).codegen('main') { }
        groovy.extensions.getByType(GraphQLToolsExtension).codegen('main') { }

        then:
        java.extensions.getByType(GraphQLToolsExtension).codegenSpecs.getByName('main').language.get() == Language.JAVA
        groovy.extensions.getByType(GraphQLToolsExtension).codegenSpecs.getByName('main').language.get() == Language.JAVA
    }

    def "the language the plugin sets on a spec is the default of Options"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('io.micronaut.graphql.tools')
        project.extensions.getByType(GraphQLToolsExtension).codegen('main') { }

        expect:
        project.extensions.getByType(GraphQLToolsExtension).codegenSpecs.getByName('main').language.get().name() ==
                Options.builder().build().language().name()
    }

    def "a client spec generates Java even when the Groovy plugin is applied"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('groovy')
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        when:
        extension.codegen('client') { it.mode.set(Mode.CLIENT) }

        then:
        extension.codegenSpecs.getByName('client').language.get() == Language.JAVA
    }

    def "the operation directories are an input of a client task only, and are empty by default, which reads the schema directories"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def extension = project.extensions.getByType(GraphQLToolsExtension)
        def operations = project.file('operations')

        when:
        extension.codegen('server') { it.schemaDirs.from(project.file('sdl')) }
        extension.codegen('shared') { it.mode.set(Mode.CLIENT); it.schemaDirs.from(project.file('sdl')) }
        extension.codegen('split') {
            it.mode.set(Mode.CLIENT)
            it.schemaDirs.from(project.file('sdl'))
            it.client.operations.dirs.from(operations, project.file('../shared-operations'))
        }

        then:
        project.tasks.getByName('generateServerGraphQL').operationDirectories.files.empty
        project.tasks.getByName('generateSharedGraphQL').operationDirectories.files.empty
        project.tasks.getByName('generateSplitGraphQL').operationDirectories.files ==
                [operations, project.file('../shared-operations')] as Set
    }

    def "a disabled spec adds no source directory or dependency and skips its task"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('java')
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def extension = project.extensions.getByType(GraphQLToolsExtension)

        when:
        extension.codegen { it.enabled.set(false) }
        extension.codegen('client') { it.mode.set(Mode.CLIENT); it.packageName.set('example') }
        def java = project.extensions.getByType(JavaPluginExtension).sourceSets.getByName('main')
        project.evaluate()

        then:
        !java.java.srcDirs.contains(project.file('build/generated/sources/graphqlTools/main'))
        java.java.srcDirs.contains(project.file('build/generated/sources/graphqlTools/client'))
        java.resources.srcDirs.contains(project.file('build/generated/resources/graphqlTools-module'))
        project.configurations.implementation.dependencies*.name == ['micronaut-graphql-tools-client']
        !project.tasks.getByName('generateGraphQL').onlyIf.isSatisfiedBy(project.tasks.getByName('generateGraphQL'))
        project.tasks.getByName('generateClientGraphQL').onlyIf.isSatisfiedBy(project.tasks.getByName('generateClientGraphQL'))
    }

    def "enabled specs contribute to one merged resource root, with publishTypeMappings selecting each spec"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('java')
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def extension = project.extensions.getByType(GraphQLToolsExtension)
        extension.codegen { it.packageName.set('example') }
        extension.codegen('second') { it.packageName.set('example.second') }
        def resources = project.extensions.getByType(JavaPluginExtension).sourceSets.getByName('main').resources
        project.evaluate()

        when:
        resources.srcDirs

        then:
        resources.srcDirs.contains(project.file('build/generated/resources/graphqlTools-module'))
        !resources.srcDirs.contains(project.file('build/generated/resources/graphqlTools/main'))
        !resources.srcDirs.contains(project.file('build/generated/resources/graphqlTools/second'))
        project.tasks.getByName('mergeGraphQLResources').specs.get().values()*.publishes*.get() == [true, true]

        when:
        extension.codegen('second') { it.publishTypeMappings.set(false) }

        then:
        resources.srcDirs.contains(project.file('build/generated/resources/graphqlTools-module'))
        project.tasks.getByName('mergeGraphQLResources').specs.get().values()*.publishes*.get() == [true, false]
    }

    def "binding index resources are merged for specs that do not publish type mappings"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('java')
        project.pluginManager.apply('io.micronaut.graphql.tools')
        def extension = project.extensions.getByType(GraphQLToolsExtension)
        extension.codegen('first') {
            it.packageName.set('example.first')
            it.publishTypeMappings.set(false)
            it.generateBindingIndex.set(true)
        }
        extension.codegen('second') {
            it.packageName.set('example.second')
            it.publishTypeMappings.set(false)
        }
        project.evaluate()

        when:
        def merge = project.tasks.getByName('mergeGraphQLResources')
        def specs = merge.specs.get()

        then:
        specs.first.publishes.get() == false
        specs.first.generatesBindingIndex.get()
        !specs.second.generatesBindingIndex.get()
        merge.taskDependencies.getDependencies(merge).contains(project.tasks.getByName('generateFirstGraphQL'))
        !merge.taskDependencies.getDependencies(merge).contains(project.tasks.getByName('generateSecondGraphQL'))
    }

    def "the Java source set has the output directory, and the compile and sources tasks depend on the generation without mustRunAfter"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('java')
        project.pluginManager.apply('io.micronaut.graphql.tools')
        project.java.withSourcesJar()
        project.extensions.getByType(GraphQLToolsExtension).codegen('main') { }
        project.evaluate()
        def generate = project.tasks.getByName('generateGraphQL')

        expect:
        project.sourceSets.main.java.srcDirs.contains(generate.outputDirectory.get().asFile)
        ['compileJava', 'sourcesJar'].every { project.tasks.getByName(it).taskDependencies.getDependencies(null).contains(generate) }
        // the generation runs after the opt-in download when both are requested, and after nothing else
        generate.mustRunAfter.getDependencies(generate)*.name == ['downloadGraphQLSchema']
        project.tasks.every { it.mustRunAfter.getDependencies(it).every { dependency -> dependency != generate } }
    }

    def "the Groovy compile task depends on the generation, and an explicit Groovy language wires the Groovy source set"() {
        given:
        def project = ProjectBuilder.builder().build()
        project.pluginManager.apply('groovy')
        project.pluginManager.apply('io.micronaut.graphql.tools')
        project.extensions.getByType(GraphQLToolsExtension).codegen { it.language.set(Language.GROOVY) }
        project.evaluate()
        def generate = project.tasks.getByName('generateGraphQL')

        expect:
        project.sourceSets.main.groovy.srcDirs.contains(generate.outputDirectory.get().asFile)
        !project.sourceSets.main.java.srcDirs.contains(generate.outputDirectory.get().asFile)
        project.tasks.getByName('compileGroovy').taskDependencies.getDependencies(null).contains(generate)
    }
}
