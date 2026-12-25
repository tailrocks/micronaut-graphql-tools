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

import org.gradle.testkit.runner.TaskOutcome


/**
 * The compile-time wiring: graphqlTools.schemaDirs reaches the processor for javac, the Groovy compiler, KSP and kapt, and only
 * for a compiler that has the processor declared. The processor is declared but never resolved: the scenarios read the options.
 */
class CompileTimeWiringFunctionalSpec extends PluginFunctionalSpec {

    private static final String PROCESSOR = 'io.micronaut.graphql.tools:micronaut-graphql-tools-processor:0'

    def "javac gets the schema directory and the module directory when the processor is declared on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild() + """
            dependencies {
                annotationProcessor("$PROCESSOR")
            }
            tasks.register("report") {
                val compile = tasks.named<JavaCompile>("compileJava")
                doLast {
                    compile.get().options.compilerArgumentProviders.forEach { println("ARGS=" + it.asArguments().toList()) }
                }
            }
        """.stripIndent())

        when:
        def output = build(gradle, 'report').output

        then:
        output.contains("-Amicronaut.graphql.tools.processor.schema.dirs=${project.toRealPath()}/src/main/resources/graphql")
        output.contains("-Amicronaut.graphql.tools.processor.module.dir=${project.toRealPath()}")

        where:
        gradle << GRADLE_VERSIONS
    }

    def "javac gets no option when the processor is not declared on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild() + '''
            tasks.register("report") {
                val compile = tasks.named<JavaCompile>("compileJava")
                doLast { println("PROVIDERS=" + compile.get().options.compilerArgumentProviders.size) }
            }
        ''')

        when:
        def output = build(gradle, 'report').output

        then:
        output.contains('PROVIDERS=0')

        where:
        gradle << GRADLE_VERSIONS
    }

    def "the Groovy compiler gets the schema directory as a system property of its JVM on Gradle #gradle"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', kotlinBuild('codegen { packageName = "example" }', 'groovy') + """
            dependencies {
                compileOnly("$PROCESSOR")
            }
            tasks.register("report") {
                val compile = tasks.named<GroovyCompile>("compileGroovy")
                doLast { println("JVMARGS=" + compile.get().options.forkOptions.allJvmArgs) }
            }
        """.stripIndent())

        when:
        def output = build(gradle, 'report').output

        then:
        output.contains("-Dmicronaut.graphql.tools.processor.schema.dirs=${project.toRealPath()}/src/main/resources/graphql")

        where:
        gradle << GRADLE_VERSIONS
    }

    def "KSP gets the schema directory as an argument when the processor is declared"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', """
            plugins {
                id("org.jetbrains.kotlin.jvm") version "${System.getProperty('plugin.kotlin')}"
                id("com.google.devtools.ksp") version "${System.getProperty('plugin.ksp')}"
                id("io.micronaut.graphql.tools")
            }
            repositories { mavenCentral() }
            graphqlTools { addRuntimeDependency = false }
            dependencies { ksp("$PROCESSOR") }
            tasks.register("report") {
                val ksp = project.extensions.getByName("ksp") as com.google.devtools.ksp.gradle.KspExtension
                doLast { println("KSP=" + ksp.arguments + tasks.getByName("kspKotlin").inputs.properties) }
            }
        """.stripIndent())

        when:
        def output = build(CURRENT, 'report').output

        then:
        output.contains("micronaut.graphql.tools.processor.schema.dirs=src/main/resources/graphql")
    }

    def "kapt gets the schema directory as an argument when the processor is declared"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', """
            plugins {
                id("org.jetbrains.kotlin.jvm") version "${System.getProperty('plugin.kotlin')}"
                id("org.jetbrains.kotlin.kapt") version "${System.getProperty('plugin.kotlin')}"
                id("io.micronaut.graphql.tools")
            }
            repositories { mavenCentral() }
            graphqlTools { addRuntimeDependency = false }
            dependencies { kapt("$PROCESSOR") }
            tasks.register("report") {
                val kapt = project.extensions.getByName("kapt") as org.jetbrains.kotlin.gradle.plugin.KaptExtension
                doLast { println("KAPT=" + kapt.getAdditionalArguments(project, null, null) + tasks.getByName("kaptKotlin").javaClass.methods.filter { it.name == "getAnnotationProcessorOptionProviders" }.flatMap { (it.invoke(tasks.getByName("kaptKotlin")) as List<*>).flatMap { p -> (p as List<*>).flatMap { (it as org.gradle.process.CommandLineArgumentProvider).asArguments() } } }) }
            }
        """.stripIndent())

        when:
        def output = build(CURRENT, 'report').output

        then:
        output.contains("micronaut.graphql.tools.processor.schema.dirs=${project.toRealPath()}/src/main/resources/graphql")
    }

    def "kapt passes the schema directory to the processor with Kotlin #kotlin"() {
        given:
        settings()
        schema()
        write('src/main/kotlin/A.kt', 'class A')
        write('gradle.properties', project.resolve('gradle.properties').toFile().text + 'kotlin.jvm.target.validation.mode=warning\n')
        def stub = stubProcessorRepository(project.resolve('stub'))
        write('build.gradle.kts', kotlinBuild('codegen { enabled = false }', "id(\"org.jetbrains.kotlin.jvm\") version \"$kotlin\"\n id(\"org.jetbrains.kotlin.kapt\") version \"$kotlin\"")
                .replace('mavenCentral()', "mavenCentral()\n maven { url = uri(\"$stub\") }")
                .replace('filter { includeGroup("io.micronaut.graphql.tools") }', 'filter { includeModule("io.micronaut.graphql.tools", "micronaut-graphql-tools-codegen") }')
                + "\ndependencies { kapt(\"io.micronaut.graphql.tools:micronaut-graphql-tools-processor:$VERSION\") }\n")

        when:
        def result = build(CURRENT, 'kaptKotlin')

        then:
        outcome(result, ':kaptKotlin') == TaskOutcome.SUCCESS

        where:
        kotlin << [System.getProperty('plugin.kotlin'), '2.2.21', '2.3.20']
    }

    def "the language Kotlin makes the output a Kotlin source directory, and the default stays Java"() {
        given:
        settings()
        schema()
        write('build.gradle.kts', """
            import io.micronaut.graphql.tools.gradle.options.*
            import io.micronaut.graphql.tools.gradle.options.client.*

            plugins {
                id("org.jetbrains.kotlin.jvm") version "${System.getProperty('plugin.kotlin')}"
                id("io.micronaut.graphql.tools")
            }
            repositories { mavenCentral() }
            graphqlTools {
                addRuntimeDependency = false
                codegen { }
            }
            tasks.register("report") {
                val language = graphqlTools.codegenSpecs.getByName("main").language
                val kotlinDirs = kotlin.sourceSets.getByName("main").kotlin.srcDirs
                val javaDirs = sourceSets.getByName("main").java.srcDirs
                doLast {
                    println("JAVA_DIRS=" + javaDirs.map { it.path })
                    println("LANGUAGE=" + language.get())
                    println("KOTLIN_DIRS=" + kotlinDirs.map { it.path })
                }
            }
        """.stripIndent())

        when:
        def defaults = build(CURRENT, 'report').output
        write('build.gradle.kts', project.resolve('build.gradle.kts').text.replace('codegen { }', 'codegen { language = Language.KOTLIN }'))
        def explicit = build(CURRENT, 'report').output

        then:
        defaults.contains('LANGUAGE=JAVA')
        defaults.readLines().find { it.startsWith('JAVA_DIRS=') }.contains('build/generated/sources/graphqlTools/main')
        explicit.contains('LANGUAGE=KOTLIN')
        !explicit.readLines().find { it.startsWith('JAVA_DIRS=') }.contains('graphqlTools')
        explicit.readLines().find { it.startsWith('KOTLIN_DIRS=') }.contains('build/generated/sources/graphqlTools/main')
    }
}
